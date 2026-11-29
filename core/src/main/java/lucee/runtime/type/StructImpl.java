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

	private void writeObject(java.io.ObjectOutputStream out) throws IOException {
		out.writeInt(type);
		Key[] keys = keys();
		out.writeInt(keys.length);
		for (Key key: keys) {
			out.writeObject(key);
			out.writeObject(get(key, null));
		}
	}

	private void readObject(java.io.ObjectInputStream in) throws IOException, ClassNotFoundException {
		type = in.readInt();
		int n = in.readInt();
		backend = newBackend(type, Math.max(DEFAULT_INITIAL_CAPACITY, n), -1);
		for (int i = 0; i < n; i++) {
			backend.put((Collection.Key) in.readObject(), in.readObject());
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

	protected boolean isConverted() {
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