/**
 * Copyright (c) 2014, the Railo Company Ltd.
 * Copyright (c) 2015, Lucee Association Switzerland
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either 
 * version 2.1 of the License, or (at your option) any later version.
 * 
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 * 
 * You should have received a copy of the GNU Lesser General Public 
 * License along with this library.  If not, see <http://www.gnu.org/licenses/>.
 * 
 */
package lucee.runtime.type;

import java.io.IOException;
import java.io.ObjectStreamField;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import lucee.commons.collection.AccessOrderLimitedSizeMap;
import lucee.commons.collection.MapFactory;
import lucee.commons.collection.RefMap;
import lucee.commons.collection.RefMap.ReferenceType;
import lucee.commons.io.SystemUtil;
import lucee.commons.lang.ExceptionUtil;
import lucee.runtime.op.Caster;
import lucee.commons.math.MathUtil;
import lucee.runtime.PageContext;
import lucee.runtime.config.NullSupportHelper;
import lucee.runtime.dump.DumpData;
import lucee.runtime.dump.DumpProperties;
import lucee.runtime.exp.ExpressionException;
import lucee.runtime.exp.PageException;
import lucee.runtime.functions.struct.StructNew;
import lucee.runtime.op.Duplicator;
import lucee.runtime.op.ThreadLocalDuplication;
import lucee.runtime.type.it.StringIterator;
import lucee.runtime.type.util.ListUtil;
import lucee.runtime.type.util.StructSupport;
import lucee.runtime.type.util.StructUtil;

/**
 * CFML data type struct
 */
public class StructImpl extends StructSupport {
	private static final long serialVersionUID = 1421746759512286393L;
	/**
	 * The wire format of Lucee 7, declared by hand so the descriptor Java validates against a stream
	 * still matches it. Declared as {@code ObjectStreamField[]} - as {@code Object[]} it is ignored and
	 * Java falls back to reflecting the instance fields, which is exactly what broke 7.x struct streams.
	 * The order below is the wire order.
	 */
	private static final ObjectStreamField[] serialPersistentFields = { new ObjectStreamField( "type", int.class ),
			new ObjectStreamField( "map", java.util.Map.class ) };
	public static final int TYPE_LINKED_NOT_SYNC = 100;
	public static final int TYPE_LINKED_CASESENSITIVE = 256;
	public static final int TYPE_CASESENSITIVE = 512;
	public static final int TYPE_MAX = 1024;
	public static final int TYPE_KV = 2048;
	public static final int TYPE_KV_LINKED = 4096;
	public static final int DEFAULT_INITIAL_CAPACITY = 32;
	public static final Object NULL = new Object();

	private KVBackend backend;
	private int type;

	public static final int DEFAULT_TYPE;
	public static final boolean KV_BACKEND;

	/**
	 * Turn every blind {@code commit()} into a validated one and throw when the keys were not distinct.
	 * Permanently off in production: it exists so a test JVM can assert the distinctness proofs the call
	 * sites carry, over the whole CFML suite instead of one hand-written case. A system property rather
	 * than an {@code assert} because the test JVM runs without {@code -ea}.
	 */
	private static final boolean VALIDATE_BATCH = Caster.toBooleanValue( SystemUtil.getSystemPropOrEnvVar( "lucee.scope.batch.validate", "false" ), false );

	static {
		DEFAULT_TYPE = StructNew.toType(SystemUtil.getSystemPropOrEnvVar("lucee.struct.type", null), TYPE_SYNC);
		KV_BACKEND = Caster.toBooleanValue(SystemUtil.getSystemPropOrEnvVar("lucee.scope.kvbackend", "true"), true);
	}

	/**
	 * default constructor
	 */
	public StructImpl() {
		this(StructImpl.DEFAULT_TYPE, DEFAULT_INITIAL_CAPACITY);// asx
	}

	/**
	 * This implementation spares its clients from the unspecified, generally chaotic ordering provided
	 * by normally Struct , without incurring the increased cost associated with TreeMap. It can be used
	 * to produce a copy of a map that has the same order as the original
	 * 
	 * @param type
	 */
	public StructImpl(int type) {
		this(type, DEFAULT_INITIAL_CAPACITY);
	}

	/**
	 * This implementation spares its clients from the unspecified, generally chaotic ordering provided
	 * by normally Struct , without incurring the increased cost associated with TreeMap. It can be used
	 * to produce a copy of a map that has the same order as the original
	 * 
	 * @param type
	 * @param initialCapacity initial capacity - MUST be a power of two.
	 */
	public StructImpl(int type, int initialCapacity) {
		this(type, initialCapacity, -1);
	}

	public StructImpl(int type, int initialCapacity, int max) {
		backend = newBackend(type, initialCapacity, max);
		this.type = type;
	}

	/**
	 * The storage a type asks for. One chain, next to the TYPE_* constants it switches on: the seam
	 * owns the dispatch, it does not get to own the constructor.
	 */
	static KVBackend newBackend(int type, int capacity, int max) {
		if (type == TYPE_KV) {
			return new KeyValueHolder( TYPE_KV, capacity );
		}
		if (type == TYPE_KV_LINKED) {
			// the fallback must keep declaration order: positional arguments, structKeyArray() and for-in
			// all follow it, and a concurrent map would scramble it
			return new KeyValueHolder( TYPE_KV_LINKED, capacity );
		}

		Map<Collection.Key, Object> map;
		if (type == TYPE_REGULAR) map = new HashMap<Collection.Key, Object>( capacity );
		else if (type == TYPE_SYNC) map = MapFactory.getConcurrentMap( capacity );
		else if (type == TYPE_SOFT) map = Collections.synchronizedMap( new RefMap<Collection.Key, Object>( ReferenceType.SOFT, capacity, 0.75f ) );
		else if (type == TYPE_MAX) map = Collections.synchronizedMap( new AccessOrderLimitedSizeMap<Collection.Key, Object>( max, capacity ) );
		else if (type == TYPE_LINKED) map = Collections.synchronizedMap( new LinkedHashMap<Collection.Key, Object>( capacity ) );
		else if (type == TYPE_LINKED_NOT_SYNC || type == TYPE_LINKED_CASESENSITIVE) map = new LinkedHashMap<Collection.Key, Object>( capacity );
		else if (type == TYPE_WEAKED) map = Collections.synchronizedMap( new WeakHashMap<Collection.Key, Object>( capacity ) );
		else map = new HashMap<Collection.Key, Object>( capacity );

		return new MapBackend( map, type, max );
	}

	/**
	 * The two fields Lucee 7 wrote. Snapshot through {@code keys()}/{@code get()}, not the backend, so a
	 * subclass that overrides the accessors ({@code StructImplString} keeps its own map) still serialises
	 * what it actually holds. The snapshot is always a JDK map: its concrete class goes on the wire, and a
	 * Lucee map class ({@code ConcurrentHashMapNullSupportJDK}) is a {@code ClassNotFoundException} on 7.0.
	 */
	private void writeObject(java.io.ObjectOutputStream out) throws IOException {
		java.io.ObjectOutputStream.PutField fields = out.putFields();
		fields.put( "type", wireType( type ) );
		Map<Collection.Key, Object> snapshot = new LinkedHashMap<Collection.Key, Object>();
		for ( Key key: keys() ) snapshot.put( key, get( key, null ) );
		fields.put( "map", snapshot );
		out.writeFields();
	}

	/** Strip the storage bits a stream must never carry, and restore the legacy bit they stood for. */
	static int wireType(int type) {
		int wire = type & ~( TYPE_KV | TYPE_KV_LINKED );
		if ( wire == 0 ) return ( type & TYPE_KV_LINKED ) != 0 ? Struct.TYPE_LINKED : Struct.TYPE_REGULAR;
		return wire;
	}

	/**
	 * The type a stream is read into: the sanitised wire value, then this build's gate. A stream says
	 * ordered, synced or case-sensitive - it never says {@code Holder} or {@code Map}.
	 */
	static int backendType(int wire) {
		int base = wireType( wire );
		if ( !KV_BACKEND ) return base;
		if ( base == Struct.TYPE_REGULAR ) return TYPE_KV;
		if ( base == TYPE_LINKED_NOT_SYNC ) return TYPE_KV_LINKED;
		return base;
	}

	private void readObject(java.io.ObjectInputStream in) throws IOException, ClassNotFoundException {
		java.io.ObjectInputStream.GetField fields = in.readFields();
		int wire = ( (Integer) fields.get( "type", Struct.TYPE_REGULAR ) ).intValue();
		Map<Collection.Key, Object> map = (Map<Collection.Key, Object>) fields.get( "map", null );
		int n = map == null ? 0 : map.size();
		type = backendType( wire );
		backend = newBackend( type, Math.max( DEFAULT_INITIAL_CAPACITY, n ), -1 );
		if ( map != null ) {
			for ( Map.Entry<Collection.Key, Object> entry: map.entrySet() ) {
				backend.put( entry.getKey(), entry.getValue() );
			}
		}
	}

	public boolean makeSynchronized() {
		if (!backend.sync()) return false;
		this.type = backend.syncType();
		return true;
	}

	/**
	 * Calculate optimal initial capacity for a struct with known size. Accounts for HashMap's default
	 * load factor (0.75) to avoid resize operations.
	 *
	 * @param size expected number of entries
	 * @param min minimum capacity (should be power of 2)
	 * @return optimal capacity as power of 2
	 */
	public static int optimalCapacity(int size, int min) {
		// HashMap resizes when size exceeds capacity * loadFactor (0.75)
		// So we need: capacity * 0.75 >= size
		// Therefore: capacity >= size / 0.75
		int needed = (int) (size / 0.75f) + 1;
		return MathUtil.nextPowerOfTwo(needed, min);
	}

	@Override
	public int getType() {
		return type;
	}

	/** 0-based positional read, for a scope addressed by argument number. */
	protected Object getAt(int index) {
		return backend.getAt(index);
	}

	/** Same positional read, with the absent marker the caller chooses. */
	protected Object getAt(int index, Object missing) {
		Object v = backend.getAt(index);
		return v == KVBackend.NOT_FOUND ? missing : v;
	}

	/** The one-way conversion boundary. Only operations that genuinely need a Map call this. */
	protected Map<Collection.Key, Object> asMap() {
		return backend.asMap();
	}

	public boolean isConverted() {
		return backend.isConverted();
	}

	/**
	 * ordered-ness of the backing storage. The backend answers, so a scope reports correctly even though
	 * ScopeSupport overrides getType() to return the scope id, and the verdict survives a conversion.
	 */
	public boolean isOrdered() {
		return backend.ordered();
	}

	@Override
	public DumpData toDumpData(PageContext pageContext, int maxlevel, DumpProperties properties) {
		int type = getType();
		String subject = type == Struct.TYPE_REGULAR || type == Struct.TYPE_SYNC || type == Struct.TYPE_UNDEFINED ? "Struct" : "Struct (" + StructUtil.toType(type, "") + ")";

		return StructUtil.toDumpTable(this, subject, pageContext, maxlevel, properties);
	}

	@Override
	public Object get(Collection.Key key, Object defaultValue) {
		Object val = backend.get(key);
		if (val == KVBackend.NOT_FOUND) return defaultValue;
		if (val == null && !NullSupportHelper.full()) return defaultValue;
		return val;
	}

	@Override
	public Object get(PageContext pc, Collection.Key key, Object defaultValue) {
		Object val = backend.get(key);
		if (val == KVBackend.NOT_FOUND) return defaultValue;
		if (val == null && !NullSupportHelper.full(pc)) return defaultValue;
		return val;
	}

	public Object g(Collection.Key key, Object defaultValue) {
		Object val = backend.get(key);
		return val == KVBackend.NOT_FOUND ? defaultValue : val;
	}

	public Object g(Collection.Key key) throws PageException {
		Object res = backend.get(key);
		if (res != KVBackend.NOT_FOUND) return res;
		throw StructSupport.invalidKey(null, this, key, null);
	}

	@Override
	public Object get(Collection.Key key) throws PageException {
		Object res = backend.get(key);
		if (res == KVBackend.NOT_FOUND) throw StructSupport.invalidKey(null, this, key, null);
		if (res == null && !NullSupportHelper.full()) {
			throw StructSupport.invalidKey(null, this, key, null);
		}
		return res;
	}

	@Override
	public Object get(PageContext pc, Key key) throws PageException {
		Object res = backend.get(key);
		if (res == KVBackend.NOT_FOUND) throw StructSupport.invalidKey(null, this, key, null);
		if (res == null && !NullSupportHelper.full(pc)) {
			throw StructSupport.invalidKey(null, this, key, null);
		}
		return res;
	}

	@Override
	public Object set(Collection.Key key, Object value) throws PageException {
		backend.put(key, value);
		return value;
	}

	@Override
	public Object setEL(Collection.Key key, Object value) {
		backend.put(key, value);
		return value;
	}

	@Override
	public int size() {
		return backend.size();
	}

	@Override
	public Collection.Key[] keys() {
		try {
			return backend.keys();
		}
		catch (Throwable t) {
			ExceptionUtil.rethrowIfNecessary(t);
			Map<Key, Object> snapshot = backend.asMap();
			Set<Key> set = snapshot.keySet();
			Collection.Key[] keys = new Collection.Key[set.size()];
			Iterator<Key> it = set.iterator();
			int count = 0;
			while (it.hasNext() && keys.length > count) {
				keys[count++] = KeyImpl.toKey(it.next(), null);
			}
			return keys;
		}
	}

	/**
	 * first key in iteration order without copying the keys, only meaningful for ordered structs
	 * 
	 * @return the first key or null if the struct is empty
	 */
	public Collection.Key getFirstKey() {
		return backend.firstKey();
	}

	/**
	 * last key in iteration order without copying the keys, only meaningful for ordered structs
	 * 
	 * @return the last key or null if the struct is empty
	 */
	public Collection.Key getLastKey() {
		return backend.lastKey();
	}

	@Override
	public Object remove(Collection.Key key) throws PageException {
		Object res = backend.remove(key);
		if (res == KVBackend.NOT_FOUND) throw new ExpressionException("can't remove key [" + key + "] from struct, key does not exist");
		if (res != null || NullSupportHelper.full()) return res;
		throw new ExpressionException("can't remove key [" + key + "] from struct, key value is [null] what is equal do not existing in case full null support is not enabled");
	}

	@Override
	public Object removeEL(Collection.Key key) {
		Object res = backend.remove(key);
		return res == KVBackend.NOT_FOUND ? null : res;
	}

	@Override
	public Object remove(Collection.Key key, Object defaultValue) {
		Object res = backend.remove(key);
		if (res == KVBackend.NOT_FOUND) return defaultValue;
		if (res != null || NullSupportHelper.full()) return res;
		return defaultValue;
	}

	@Override
	public void clear() {
		backend.clear();
	}

	/** Pre-size the backing storage. A no-op on the map-backed type, and on a negative hint. */
	public void ensureCapacity( int capacity ) {
		if ( capacity < 0 ) return;
		backend.ensureCapacity( capacity );
	}

	/**
	 * Fill this struct in bulk. Never returns {@code null}: a struct whose storage cannot take the batch -
	 * a map-backed type, a holder that has been synced or converted, or one another thread is writing to -
	 * hands back a batch that routes every {@code put} through {@code setEL}, so the caller writes one loop
	 * whether or not the fast path fired.
	 *
	 * The fast path assumes a single writer and a fill that is finished before anything else touches the
	 * struct, because the batch writes plain stores into the arrays and publishes with one write to
	 * {@code count}. A caller that cannot prove that writes through ordinary {@code put}.
	 */
	public Batch batch( int count ) {
		if ( backend instanceof KeyValueHolder ) {
			KeyValueHolder kv = (KeyValueHolder) backend;
			KeyValueHolder.Holder x = kv.bulkHolder( count );
			if ( x != null ) {
				Batch batch = x.batch;
				if ( batch == null ) {
					batch = new Batch( this, kv );
					x.batch = batch;
				}
				batch.target = this;
				batch.open( x );
				return batch;
			}
			// no presize here: a published holder must not be resized by a fill nobody has committed
			return new Batch( this, kv );
		}
		ensureCapacity( count );
		return new Batch( this, null );
	}

	/** The raw KV holder backend when this struct is holder-backed, else {@code null}. */
	KeyValueHolder kvHolder() {
		return backend instanceof KeyValueHolder ? (KeyValueHolder) backend : null;
	}

	/**
	 * A bulk fill over a struct. Reused across {@code reset()} on a pooled scope, so taking a batch costs no
	 * allocation once the holder has been presized.
	 */
	public static final class Batch implements AutoCloseable {
		// re-pointed on every batch(): a pooled holder is handed to a different StructImpl after reset(), and
		// a cached handle still referencing the old one keeps that struct alive.
		private StructImpl target;
		private final KeyValueHolder kv;
		private KeyValueHolder.Holder x;		// null: fallback mode
		private Object[] data;
		private long[] hashes;
		private int cursor;
		private boolean committed;
		private boolean failed;

		Batch( StructImpl target, KeyValueHolder kv ) {
			this.target = target;
			this.kv = kv;
		}

		void open( KeyValueHolder.Holder x ) {
			this.x = x;
			this.data = x.data;
			this.hashes = x.hashes;
			cursor = 0;
			committed = false;
			failed = false;
		}

		public void put( Collection.Key key, Object value ) {
			checkUsable();
			if ( x == null ) {
				target.setEL( key, value );
				return;
			}
			putFast( key, key.hash(), value );
		}

		/** The {@code hash} is used on the fast path and ignored in fallback mode, where {@code setEL} hashes the key itself. */
		public void put( Collection.Key key, long hash, Object value ) {
			checkUsable();
			if ( x == null ) {
				target.setEL( key, value );
				return;
			}
			putFast( key, hash, value );
		}

		/** Same contract in both modes - a batch is finished once it is committed or discarded. */
		private void checkUsable() {
			if ( failed ) throw new IllegalStateException( "this batch was discarded after a failed validation" );
			if ( committed ) throw new IllegalStateException( "this batch is already committed" );
		}

		private void putFast( Collection.Key key, long hash, Object value ) {
			data[ cursor * 2 ] = key;
			hashes[ cursor ] = hash;
			data[ cursor * 2 + 1 ] = value;
			cursor++;
		}

		/**
		 * Publish the fill without checking anything. Only valid when the caller can prove the keys are
		 * distinct, and every production call site states that proof rather than delegating it here.
		 *
		 * A fill is distinct by construction in two cases: declared argument names, where a duplicate
		 * parameter name is a compile error, and a struct source, where the keys are a map's keys before
		 * the fill sees them. The one collision left is a positional key renamed onto a declared name,
		 * which the caller de-aliases as it fills. A source that cannot make that claim - a raw
		 * {@code java.util.Map} through the extension axis, where {@code Caster.toKey} collapses
		 * {@code Integer 1} and {@code String "1"} onto the same key - makes its keys distinct before it
		 * puts them, instead of paying for a validation pass on every other call site.
		 *
		 * {@code lucee.scope.batch.validate} swaps this for a validated commit so a test JVM asserts those
		 * proofs under the whole CFML suite. It is never set in production.
		 */
		public void commit() {
			if ( VALIDATE_BATCH ) {
				if ( !commitValidated() ) throw new IllegalStateException( "batch keys were not distinct" );
				return;
			}
			if ( committed || failed ) return;
			if ( x != null ) kv.commitBulk( x, cursor );
			// the batch is finished either way, and Holder.batch keeps the handle alive across a pooled
			// release - leaving target set would hold on to the previous request's scope until the next batch()
			committed = true;
			target = null;
		}

		/**
		 * Commit only if every hash in the fill is present and distinct. {@code false} means nothing was
		 * published: the fill is discarded and the struct is empty again, so the caller can rebuild through
		 * {@code setEL} on the same struct - which is the only thing a scope holding its own reference can do.
		 *
		 * Not a production path. Distinctness is proved at the call site and published through
		 * {@link #commit()}; this exists so a test can assert the proof, directly or through
		 * {@code lucee.scope.batch.validate} which routes every {@code commit()} here.
		 */
		public boolean commitValidated() {
			if ( committed ) return true;
			if ( failed ) return false;
			if ( x == null ) {
				committed = true;
				target = null;
				return true;
			}
			if ( !kv.validateBulk( x, cursor ) ) {
				kv.discardBulk( x, cursor );
				cursor = 0;
				failed = true;
				target = null;
				return false;
			}
			kv.commitBulk( x, cursor );
			committed = true;
			target = null;
			return true;
		}

		/** Abandon the fill, leaving the holder genuinely empty. Clears up to {@code cursor} rather than {@code count}
		 * because a fill can discard before it published anything, and nulls {@code x.batch} so the next fill on this
		 * holder starts at a fresh {@code cursor} - which is what makes a stale cursor unable to outlive a discard. */
		public void discard() {
			if ( committed || failed ) return;
			if ( x != null ) kv.discardBulk( x, cursor );
			cursor = 0;
			failed = true;
			target = null;
		}

		/**
		 * Expose the fill to readers at the current cursor. Only valid on an unbound holder, where no other
		 * thread has loaded it: {@code count} is a plain store and the ordinary unbound append publishes one
		 * slot at a time the same way ({@code putHolder}'s {@code x.count = n + 1}), so per-slot publish adds
		 * no ordering the write path does not already lack. The cost is that a fill which escapes mid-way is
		 * visible while its arrays are only partly written - deliberate, because the alternative is an
		 * argument scope a default expression cannot read.
		 */
		void publishSlot() {
			if ( x != null ) x.count = cursor;
		}

		/** Idempotent with {@code commit()}, so a manual commit inside a try-with-resources does not double-publish. */
		@Override
		public void close() {
			commit();
		}
	}

	@Override
	public Collection duplicate(boolean deepCopy) {
		Struct sct = new StructImpl(getType());
		copy(this, sct, deepCopy);
		return sct;
	}

	public static Struct copy(Struct src, boolean deepCopy) {
		return copy(src, new StructImpl(StructImpl.TYPE_SYNC, optimalCapacity(src.size(), StructImpl.DEFAULT_INITIAL_CAPACITY)), deepCopy);
	}

	public static Struct copy(Struct src, Struct trg, boolean deepCopy) {
		boolean inside = ThreadLocalDuplication.set(src, trg);
		try {
			Iterator<Entry<Key, Object>> it = src.entryIterator();
			Entry<Key, Object> e;
			while (it.hasNext()) {
				e = it.next();
				if (!deepCopy) trg.setEL(e.getKey(), e.getValue());
				else trg.setEL(e.getKey(), Duplicator.duplicate(e.getValue(), deepCopy));
			}
		}
		finally {
			if (!inside) ThreadLocalDuplication.reset();
		}
		return trg;
	}

	@Override
	public Iterator<Collection.Key> keyIterator() {
		return backend.keyIterator();
	}

	@Override
	public Iterator<String> keysAsStringIterator() {
		return new StringIterator(keys());
	}

	@Override
	public Iterator<Entry<Key, Object>> entryIterator() {
		return backend.entryIterator();
	}

	@Override
	public Iterator<Object> valueIterator() {
		return backend.valueIterator();
	}

	@Override
	public boolean containsKey(Collection.Key key) {
		return backend.containsKey(key);
	}

	@Override
	public boolean containsKey(PageContext pc, Collection.Key key) {
		return backend.containsKey(key);
	}

	@Override
	public boolean containsValue(Object value) {
		return backend.asMap().containsValue(value);
	}

	@Override
	public java.util.Collection<Object> values() {
		return backend.asMap().values();
	}

	@Override
	public int hashCode() {
		return backend.asMap().hashCode();
	}

	@Override
	public boolean equals(Object obj) {
		if (obj == this) return true;
		if (!(obj instanceof StructImpl)) return false;
		StructImpl other = (StructImpl) obj;
		if (other.size() != size()) return false;

		Key[] a;
		Key[] b;
		Arrays.sort(a = other.keys());
		Arrays.sort(b = keys());
		if (!ListUtil.arrayToList(a, ",").equalsIgnoreCase(ListUtil.arrayToList(b, ","))) return false;
		for (Key k: a) {
			if (!other.get(k, "").equals(get(k, ""))) return false;
		}

		return true;
	}
}