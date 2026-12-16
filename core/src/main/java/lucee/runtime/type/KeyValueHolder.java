package lucee.runtime.type;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Collections;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.locks.ReentrantLock;

import lucee.commons.collection.MapFactory;
import lucee.commons.io.SystemUtil;
import lucee.commons.lang.StringUtil;
import lucee.runtime.type.Collection.Key;

/**
 * Array-backed key-value storage for a scope that never migrates into a map. Pairs live in a
 * contiguous {@code Object[]} at stride 2 with a parallel {@code long[]} of 64-bit key hashes, so a
 * lookup is a vectorized hash comparison instead of a {@code LinkedHashMap} node walk, and
 * {@code setBind(true)} is a flag flip rather than a convert-and-wrap.
 * Two modes, mirroring {@code ArrayImpl.sync} (ArrayImpl.java:124):
 * <ul>
 * <li>{@code !synced} - plain array reads and writes, no fence, no lock.</li>
 * <li>{@code synced} - lock-free validated reads, lazy-locked seqlock writes and deletes.</li>
 * </ul>
 * Deletes compact the live pairs instead of tombstoning, because {@code ArgumentImpl.getE(int)}
 * indexes positions directly and a gap would silently return the wrong argument.
 */
final class KeyValueHolder implements KVBackend {


	/** Fill this (pooled, empty) holder from src, growing the arrays only when src outgrows them. */
	void fillFrom( KeyValueHolder src ) {
		Holder x = src.h;
		int n = x.count;
		if ( h.data.length < n * 2 ) {
			h.data = new Object[ n * 2 ];
			h.hashes = new long[ n ];
		}
		System.arraycopy( x.data, 0, h.data, 0, n * 2 );
		System.arraycopy( x.hashes, 0, h.hashes, 0, n );
		h.count = n;
		h.sidecar = null;
		h.epoch = 0;
		type = src.type;
		ordered = src.ordered;
		floor = h.hashes.length;
	}

	static final Object NOT_FOUND = KVBackend.NOT_FOUND;
	/**
	 * The shared empty key array. An empty scan touches no slot, so {@code count} is the whole snapshot - an
	 * empty {@code keys()} returns this without allocating, without a fence, and without revalidating the epoch.
	 */
	static final Key[] EMPTY_KEYS = new Key[ 0 ];

	static final class Holder {
		// mutable while unbound: a request-local holder grows into the same snapshot, a synced one is replaced
		Object[] data;
		long[] hashes;
		final Object map;				// null until converted
		volatile int count;
		volatile int epoch;				// even = stable, odd = a write is in flight
		// the bulk-fill handle, cached so a pooled scope takes a batch at 0 B/op. Only resize clears it.
		StructImpl.Batch batch;
		// open-addressed index over the live slots, or null below {@link #INDEX_THRESHOLD} and after any write.
		// It holds no reference to data/hashes: the probe is handed the arrays from the holder it already has.
		Index sidecar;
		Holder( Object[] data, long[] hashes, int count, int epoch, Object map ) {
			this.data = data;
			this.hashes = hashes;
			this.count = count;
			this.epoch = epoch;
			this.map = map;
		}
	}

	private static final VarHandle COUNT, EPOCH, ELEMENT;
	private static final VarHandle OWNER, LOCK;

	static {
		try {
			MethodHandles.Lookup l = MethodHandles.lookup();
			COUNT = l.findVarHandle( Holder.class, "count", int.class );
			EPOCH = l.findVarHandle( Holder.class, "epoch", int.class );
			ELEMENT = MethodHandles.arrayElementVarHandle( Object[].class );
			OWNER = l.findVarHandle( KeyValueHolder.class, "owner", Thread.class );
			LOCK = l.findVarHandle( KeyValueHolder.class, "lock", ReentrantLock.class );
		}
		catch ( ReflectiveOperationException e ) {
			throw new ExceptionInInitializerError( e );
		}
	}

	/**
	 * Private absent-marker for the converted single probe. {@code KVBackend.NOT_FOUND} is an interface constant, so
	 * it cannot be the default value of {@code getOrDefault} without making a stored {@code NOT_FOUND} look absent.
	 */
	private static final Object ABSENT = new Object();

	/**
	 * Shifts of at least this many slots take {@code System.arraycopy}; shorter shifts take the scalar loop. Measured
	 * on x86, and the crossover moves down with the JDK: JDK 25 breaks even at tail 17, JDK 27 at about 12. 12 takes
	 * the whole 27 gain and costs 25 only in the narrow 12-17 band where the two arms already meet. Gate on the
	 * tail, never on {@code n}: deleting a late slot of a large holder is a short shift.
	 */
	static final int ARRAYCOPY_TAIL = 12;

	private int type; // non-final: pooled dup holders take the source's type in fillFrom
	// construction-time verdict: asMap() needs it after conversion, when only the map is left
	private boolean ordered;
	private volatile Holder h;
	private volatile boolean synced;
	// lazy writer lock, lifted from ArrayImpl.java:120-124. The thin CAS claims owner before the lock is
	// touched, viaLock records the inflation, and OWNER.setRelease runs before lock.unlock() so the
	// handoff to the next writer is visible.
	private volatile Thread owner;
	private volatile int holds;
	private volatile boolean viaLock;
	private volatile ReentrantLock lock;
	// Growth floor: a presized holder doubles from its own capacity, a lazy one gets 8 slots on its first put.
	private int floor;

	/**
	 * The key count at which {@code commitBulk} builds an {@link Index}. Below it the scan is 3-5 ns over 1-2 cache
	 * lines and indexing buys a fraction of a cycle for +72 to +168 B per scope, which is a net loss against a census
	 * where most scopes hold zero to four keys. It separates regimes, not crossover points: from 32 up the scan
	 * degrades toward tens of ns while the probe stays flat. Read once, so the comparison folds to a constant.
	 */
	static final int INDEX_THRESHOLD = indexThreshold();

	/**
	 * The largest slot table a {@code short[]} can address while every stored entry index stays non-negative.
	 * A slot stores an entry index, so {@code Short.MAX_VALUE} = 32_767 is the ceiling once {@code -1} (empty) and
	 * {@code -2} (deleted) are reserved. Under {@code cap < n * 2} that leaves 32_768 slots, where the deepest entry
	 * index is at most 16_383. The guard is on capacity rather than count so the invariant holds structurally however
	 * {@link #capacityFor} is later retuned; past it the holder falls back to the scan.
	 */
	static final int MAX_INDEX_SLOTS = 32_768;

	/**
	 * Read once at class-init so a same-jar A/B can force the index on or off without a recompile, which is the only
	 * way to measure it on real {@code Fill} traffic at the shipped default. {@code <= 0} and {@code Integer.MAX_VALUE}
	 * both disable it: the threshold is dormant on the caller that exists today, so the override is the instrument.
	 */
	private static int indexThreshold() {
		String raw = SystemUtil.getSystemPropOrEnvVar( "lucee.kv.index.threshold", null );
		if ( StringUtil.isEmpty( raw, true ) ) return 32;
		try {
			return Integer.parseInt( raw.trim() );
		}
		catch ( NumberFormatException e ) {
			// a typo'd override must not take the whole class out: static-init failure surfaces later as a
			// NoClassDefFoundError at every use site, which is a far worse error than the one that caused it
			throw new IllegalArgumentException( "lucee.kv.index.threshold must be an integer, got [" + raw + "]", e );
		}
	}

	/**
	 * The next power of two at or above {@code 2n}, floored at 16.
	 * <p>
	 * Nothing here reads {@code n} as a number to be trusted: {@code n << 1} wraps negative past
	 * {@code Integer.MAX_VALUE / 2}, and {@code cap <<= 1} wraps the same way once the table passes the ceiling, which
	 * turns the comparison false and spins forever. So the doubling stops at the ceiling instead - past it no real
	 * table exists and {@link #build} refuses the result on capacity. The rejection is on capacity, never on count: a
	 * count guard here would survive a change to the load factor ({@code 2n} becoming {@code 3n}) and silently start
	 * refusing tables it should build.
	 */
	static int capacityFor( int n ) {
		int cap = 16;
		while ( cap - n < n && cap <= MAX_INDEX_SLOTS ) cap <<= 1;
		return cap;
	}

	/**
	 * Open-addressed index over the holder's live slots: one {@code short} per table slot, holding the entry index or an
	 * empty/deleted sentinel. It stores no reference to {@code data} or {@code hashes} - the probe is handed the arrays off
	 * the holder it already has in hand - so a grow swaps arrays underneath it and the holder has to drop it, which is
	 * what {@code resize} and {@code reset} do. A table that mirrored writes instead of being dropped would answer from a
	 * snapshot the write already invalidated, so every write clears the field and the next read falls back to the scan.
	 */
	static final class Index {
		static final short EMPTY = -1;
		static final short DEAD = -2;

		final short[] slot;

		private Index( short[] slot ) {
			this.slot = slot;
		}

		/**
		 * One pass over a finished fill. Returns {@code null} past {@link #MAX_INDEX_SLOTS}, where the scan answers instead
		 * rather than an {@code int[]} table that would double the footprint.
		 */
		static Index build( long[] hashes, int count ) {
			int cap = capacityFor( count );
			// the rejection is on capacity, which is what keeps this honest if the load factor ever changes
			if ( cap > MAX_INDEX_SLOTS ) return null;
			short[] slot = new short[ cap ];
			// a fresh short[] is zeroed and 0 is a valid entry index, so without this every slot reads as entry 0
			Arrays.fill( slot, EMPTY );
			Index idx = new Index( slot );
			for ( int i = 0; i < count; i++ )
				idx.insertSlot( slot, hashes[ i ], i );
			return idx;
		}

		/**
		 * Open addressing with tombstone reuse: the probe remembers the first {@code DEAD} slot and takes it when the key
		 * turns out to be absent. Deferring reuse to a table-full rebuild accumulates tombstones, which turns every later
		 * probe into a longer walk and has an infinite-loop failure mode.
		 * <p>
		 * {@code DEAD} is unreachable here today and is kept deliberately. An index is only ever built by {@code commitBulk},
		 * over a holder {@code bulkHolder} has just proved empty, and every mutation clears the whole field rather than
		 * editing the table - so no slot is ever tombstoned. Two reasons it stays anyway: the {@code EMPTY}/{@code DEAD}
		 * pair is the reserved pair that caps the arm at 16_383 entries, so removing one changes documented arithmetic;
		 * and the unreachability rests on a caller invariant ({@code count == 0} at entry) this method cannot see.
		 * A future caller that refills an existing table, or an index that mirrors writes instead of dropping, reaches
		 * this branch on its first delete.
		 */
		private void insertSlot( short[] slot, long hash, int entryIndex ) {
			int mask = slot.length - 1;
			int pos = (int) ( hash & mask );
			int tomb = -1;
			for ( int step = 0; step < slot.length; step++ ) {
				short cur = slot[ pos ];
				if ( cur == EMPTY ) {
					slot[ tomb >= 0 ? tomb : pos ] = (short) entryIndex;
					return;
				}
				if ( cur == DEAD ) {
					if ( tomb < 0 ) tomb = pos;
				}
				// an occupied slot is a different key or a hash collision, and a collision must land in the next
				// slot or the second key is never indexed - the probe would walk past it to EMPTY and answer absent
				pos = ( pos + 1 ) & mask;
			}
			if ( tomb >= 0 ) slot[ tomb ] = (short) entryIndex;
		}

		/**
		 * The read the holder takes when the index is present. {@code slot}, {@code hashes} and {@code data} are three
		 * independent references rather than fields on this object, which keeps the arrays with the holder that owns them.
		 * A miss exits on the first empty slot rather than sweeping {@code n}, which is where the arm's win actually comes
		 * from - a hit already exits early in the scan it replaces.
		 */
		static Object probe( Index idx, long[] hashes, Object[] data, int count, Collection.Key key, long targetHash ) {
			short[] slot = idx.slot;
			int mask = slot.length - 1;
			int pos = (int) ( targetHash & mask );
			for ( int step = 0; step < slot.length; step++ ) {
				short cur = slot[ pos ];
				if ( cur == EMPTY ) return NOT_FOUND;
				if ( cur >= 0 && cur < count ) {
					if ( hashes[ cur ] == targetHash && key.equals( data[ cur * 2 ] ) ) return data[ cur * 2 + 1 ];
				}
				pos = ( pos + 1 ) & mask;
			}
			return NOT_FOUND;
		}
	}
	KeyValueHolder( int type, int capacity ) {
		this.type = type;
		this.ordered = type == StructImpl.TYPE_KV_LINKED;
		this.floor = (capacity > 0) ? capacity : 8;
		h = new Holder( new Object[capacity * 2], new long[capacity], 0, 0, null );
	}

	/** {@code setBind(true)}. The volatile write is the release that publishes plain stores made before it. */
	void bind() {
		VarHandle.releaseFence();
		synced = true;
	}

	boolean isSynced() {
		return synced;
	}

	@Override
	public boolean isConverted() {
		return h.map != null;
	}

	@Override
	public int size() {
		Holder x = h;
		if ( x.map != null ) return asMap().size();
		return x.count;
	}

	/** Slots currently available; sizes the map a conversion builds. */
	int capacity() {
		return h.hashes.length;
	}


	/**
	 * The unbound read, at every {@code n}: a direct scalar scan with an early exit. A hit stops near slot
	 * {@code n/2}, where a mask sweep always costs all {@code n}; past 64 a miss paid for the mask and the
	 * tail walk, so the scan wins on hits and ties on misses.
	 * {@link #getBound} scans with the same shape, so the unbound and synced reads differ only in their
	 * fences.
	 */
	private static Object scanSmall( long[] hashes, Object[] data, int n, long targetHash, Object key ) {
		for ( int i = 0; i < n; i++ ) {
			if ( hashes[i] == targetHash && key.equals( data[i * 2] ) ) return data[i * 2 + 1];
		}
		return NOT_FOUND;
	}

	/** @return the value for the key, or {@code NOT_FOUND}; a converted holder also answers NOT_FOUND */
	@Override
	public Object get( Collection.Key key ) {
		Holder x = h;
		if ( x.map != null ) return mapRead( asMap(), key );
		long targetHash = key.hash();
		if ( !synced ) {
			Index idx = x.sidecar;
			if ( idx != null ) return Index.probe( idx, x.hashes, x.data, x.count, key, targetHash );
			return scanSmall( x.hashes, x.data, x.count, targetHash, key );
		}
		return getBound( x, key, targetHash );
	}

	/** The synced seqlock read: validated scan, retry on a torn epoch, lock as the last resort. */
	private Object getBound( Holder x, Collection.Key key, long targetHash ) {
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return mapRead( asMap(), key );
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			int n = x.count;
			// an empty scope read touched no slot, so there is nothing to validate - skip the scan and the fence
			if ( n == 0 ) return NOT_FOUND;
			long[] hs = x.hashes;
			Object[] d = x.data;
			Index idx = x.sidecar;
			// the index was published before `count` and dropped by any write, so its answer is validated by the same
			// epoch check the scan's is; a hit here skips the sweep, a miss exits on the first empty slot
			Object found = idx != null ? Index.probe( idx, hs, d, n, key, targetHash ) : NOT_FOUND;
			// the scan only runs when there is no index: one early-exit scan at every size, a hit stops near slot n/2
			if ( idx == null ) {
				for ( int i = 0; i < n; i++ ) {
					if ( hs[i] == targetHash && key.equals( ELEMENT.getAcquire( d, i * 2 ) ) ) {
						found = ELEMENT.getAcquire( d, i * 2 + 1 );
						break;
					}
				}
			}
			VarHandle.acquireFence();
			if ( h == x && x.epoch == e ) return found;
		}
		return readUnderLock( key, targetHash );
	}

	/**
	 * {@code ArgumentImpl.getE(int)} - 0-based positional into the declaration order, through the map once
	 * the holder has converted: positional access must keep answering after the conversion boundary.
	 */
	@Override
	public Object getAt( int index ) {
		Holder x = h;
		if ( x.map != null ) return positionIn( asMap(), index );
		if ( index < 0 ) return NOT_FOUND;
		if ( !synced ) {
			if ( index >= x.count ) return NOT_FOUND;
			return x.data[index * 2 + 1];
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return positionIn( asMap(), index );
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			int n = x.count;
			// an out-of-range answer is validated too, so a mid-shift size transient never reads a hole
			if ( index >= n ) {
				if ( h == x && x.epoch == e ) return NOT_FOUND;
				continue;
			}
			Object v = ELEMENT.getAcquire( x.data, index * 2 + 1 );
			VarHandle.acquireFence();
			if ( h == x && x.epoch == e ) return v;
		}
		return positionUnderLock( index );
	}

	/** Validated positional key, for a live iterator step; positional access continues through the map. */
	Object getAtKey( int index ) {
		Holder x = h;
		if ( x.map != null ) return positionKeyIn( asMap(), index );
		if ( index < 0 ) return NOT_FOUND;
		if ( !synced ) {
			if ( index >= x.count ) return NOT_FOUND;
			return x.data[index * 2];
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return positionKeyIn( asMap(), index );
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			if ( index >= x.count ) {
				if ( h == x && x.epoch == e ) return NOT_FOUND;
				continue;
			}
			Object v = ELEMENT.getAcquire( x.data, index * 2 );
			VarHandle.acquireFence();
			if ( h == x && x.epoch == e ) return v;
		}
		return keyUnderLock( index );
	}

	/**
	 * One validated read for both slots of {@code index}: fills {@code out} with key and value and returns
	 * false when the index is past {@code count}. A shifted key never pairs an unshifted value. A converted
	 * holder answers from the map, so a live iterator can hand off mid-walk without losing the position.
	 */
	boolean getAtPair( int index, Object[] out ) {
		Holder x = h;
		if ( x.map != null ) return pairIn( asMap(), index, out );
		if ( index < 0 ) return false;
		if ( !synced ) {
			if ( index >= x.count ) return false;
			out[ 0 ] = x.data[ index * 2 ];
			out[ 1 ] = x.data[ index * 2 + 1 ];
			return true;
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return pairIn( asMap(), index, out );
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			int n = x.count;
			if ( index >= n ) {
				if ( h == x && x.epoch == e ) return false;
				continue;
			}
			Object[] d = x.data;
			Object key = ELEMENT.getAcquire( d, index * 2 );
			Object value = ELEMENT.getAcquire( d, index * 2 + 1 );
			VarHandle.acquireFence();
			if ( h == x && x.epoch == e ) {
				out[ 0 ] = key;
				out[ 1 ] = value;
				return true;
			}
		}
		return pairUnderLock( index, out );
	}

	/**
	 * Fill the caller's array instead of allocating one, like {@code UnifiedMap.KeySet.toArray( T[] )}. Reuse
	 * {@code dst} whenever it is big enough and terminate it with a {@code null} when it is longer than the
	 * count, so {@code dst} is the whole result and nothing is allocated.
	 * An empty scope is the one place the two {@code keys()} overloads differ: {@code count == 0} sets
	 * {@code dst[ 0 ] = null} when {@code dst.length > 0} and returns {@code dst} rather than the shared
	 * {@code EMPTY_KEYS}, because the caller handed over a buffer and keeping its identity is the contract.
	 * 
	 * @return {@code dst} when it held at least {@code count} slots, otherwise a fresh array of exactly {@code count}
	 */
	Key[] keys( Key[] dst ) {
		Holder x = h;
		if ( x.map != null ) return keysFromMap( asMap(), dst );
		if ( !synced ) {
			int n = x.count;
			Object[] d = x.data;
			Key[] out = dst.length < n ? new Key[ n ] : dst;
			for ( int i = 0; i < n; i++ ) out[ i ] = (Key) d[ i * 2 ];
			if ( out.length > n ) out[ n ] = null;
			return out;
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return keysFromMap( asMap(), dst );
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			int n = x.count;
			Object[] d = x.data;
			Key[] out = dst.length < n ? new Key[ n ] : dst;
			for ( int i = 0; i < n; i++ ) out[ i ] = (Key) ELEMENT.getAcquire( d, i * 2 );
			VarHandle.acquireFence();
			if ( h == x && x.epoch == e ) {
				if ( out.length > n ) out[ n ] = null;
				return out;
			}
		}
		return keysUnderLock( dst );
	}

	/** @return the keys in declaration order, or null when the holder has converted */
	@Override
	public Key[] keys() {
		Object[] keys = rawKeys();
		if ( keys != null ) return (Key[]) keys;
		return keysFromMap( asMap(), EMPTY_KEYS );
	}

	/** @return the keys in declaration order, or null when the holder has converted */
	private Object[] rawKeys() {
		Holder x = h;
		if ( x.map != null ) return null;
		if ( !synced ) {
			int n = x.count;
			if ( n == 0 ) return EMPTY_KEYS;
			Object[] out = new Collection.Key[n];
			for ( int i = 0; i < n; i++ ) out[i] = x.data[i * 2];
			return out;
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return null;
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			int n = x.count;
			// an empty holder touched no slot, so there is nothing torn to validate
			if ( n == 0 ) return EMPTY_KEYS;
			Object[] d = x.data;
			Object[] out = new Collection.Key[n];
			for ( int i = 0; i < n; i++ ) out[i] = ELEMENT.getAcquire( d, i * 2 );
			VarHandle.acquireFence();
			if ( h == x && x.epoch == e ) return out;
		}
		return keysUnderLock();
	}

	@Override
	public void put( Collection.Key key, Object value ) {
		if ( h.map != null ) {
			asMap().put( key, value );
			return;
		}
		putHolder( key, value, key.hash() );
	}

	/** holder-path write; the boolean result is only "the map handled it instead" */
	private boolean putHolder( Collection.Key key, Object value, long targetHash ) {
		if ( !synced ) {
			Holder x = h;
			x.sidecar = null;
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) {
				if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) {
					d[i * 2 + 1] = value;
					return false;
				}
			}
			if ( n >= hs.length ) {
				grow( n );
				x = h;
				hs = x.hashes;
				d = x.data;
			}
			hs[n] = targetHash;
			d[n * 2] = key;
			d[n * 2 + 1] = value;
			x.count = n + 1;
			return false;
		}
		return putBound( key, value, targetHash );
	}

	/**
	 * Blind append: the unbound append with the duplicate scan removed. Valid only when the target is
	 * empty or the caller can prove the keys are distinct, which is a call-site property - nothing here can
	 * check it. Every unexpected state takes the correct slow path instead of corrupting.
	 * 
	 * @return true when the holder converted and the caller must delegate to the map
	 */
	boolean putBlind( Collection.Key key, Object value ) {
		if ( h.map != null ) {
			asMap().put( key, value );
			return true;
		}
		if ( synced ) return putBound( key, value, key.hash() );
		long targetHash = key.hash();
		Holder x = h;
		x.sidecar = null;
		int n = x.count;
		long[] hs = x.hashes;
		Object[] d = x.data;
		if ( n >= hs.length ) {
			grow( n );
			x = h;
			hs = x.hashes;
			d = x.data;
		}
		// the hash is still stored: the scan on the next lookup needs it, so only the compare loop goes
		hs[n] = targetHash;
		d[n * 2] = key;
		d[n * 2 + 1] = value;
		x.count = n + 1;
		// same check-then-act hole as the scan path: convert() publishing mid-append abandons this holder,
		// so the pair above landed somewhere nobody reads again. Fall back rather than lose the write.
		if ( h != x ) return putBound( key, value, targetHash );
		return false;
	}

	private boolean putBound( Collection.Key key, Object value, long targetHash ) {
		lock();
		try {
			return putLocked( key, value, targetHash );
		}
		finally {
			unlock();
		}
	}

	private boolean putLocked( Collection.Key key, Object value, long targetHash ) {
		Holder x = h;
		x.sidecar = null;
		// A conversion can land between put()'s h.map check and this point - convert() takes the same lock and
		// publishes a NEW holder with the map. Returning here without writing would drop the put silently, so
		// the map has to be written. Found by ConvertVsPut against the model, not by any CFML test: the value
		// simply is not there, with no exception and no log.
		if ( x.map != null ) {
			Map<Collection.Key, Object> m = asMap();
			m.put( key, value );
			return true;
		}
		int n = x.count;
		long[] hs = x.hashes;
		Object[] d = x.data;
		for ( int i = 0; i < n; i++ ) {
			if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) {
				int e = x.epoch;
				// the odd epoch must be visible before any slot store, as StampedLock.tryAcquireWrite (ArrayImpl.java:586)
				EPOCH.setOpaque( x, e + 1 );
				VarHandle.storeStoreFence();
				ELEMENT.setRelease( d, i * 2 + 1, value );
				EPOCH.setRelease( x, e + 2 );
				return false;
			}
		}
		// an append needs no odd epoch: the hash and both slots are released before count, so a reader
		// that sees count advance also sees the pair, and the epoch never changes
		if ( n < hs.length ) {
			hs[n] = targetHash;
			ELEMENT.setRelease( d, n * 2, key );
			ELEMENT.setRelease( d, n * 2 + 1, value );
			COUNT.setRelease( x, n + 1 );
			return false;
		}
		// growth publishes a NEW holder carrying the new pair: one volatile write, no odd-epoch
		// window, and the old arrays stay frozen for anyone already scanning them
		growBound( x, n, key, targetHash, value );
		return false;
	}

	/** Growth of a synced holder: the new pair carries the appended entry, released before {@code count}. */
	private void growBound( Holder x, int n, Collection.Key key, long targetHash, Object value ) {
		h.sidecar = null;
		resize( Math.max( n * 2, floor ), n, 0, null );
		Holder y = h;
		long[] hs = y.hashes;
		Object[] d = y.data;
		hs[n] = targetHash;
		ELEMENT.setRelease( d, n * 2, key );
		ELEMENT.setRelease( d, n * 2 + 1, value );
		COUNT.setRelease( y, n + 1 );
	}

	@Override
	public Object remove( Collection.Key key ) {
		if ( isConverted() ) {
			Map<Collection.Key, Object> m = asMap();
			if ( !m.containsKey( key ) ) return NOT_FOUND;
			return m.remove( key );
		}
		return removeBound( key, key.hash() );
	}

	/** holder-path delete, returning the removed value or {@code NOT_FOUND}; one scan in both modes */
	public Object removeBound( Collection.Key key, long targetHash ) {
		if ( !synced ) {
			Holder x = h;
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) {
				if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) {
					Object removed = d[i * 2 + 1];
					// the shift invalidates every slot the sidecar holds; a miss shifts nothing and keeps it
					dropIndex( x );
					compactShifted( x, i, false );
					return removed;
				}
			}
			return NOT_FOUND;
		}
		lock();
		try {
			Holder x = h;
			// a concurrent convert() between remove()'s check and this lock owns the key now, so the map
			// must answer the delete or it would be silently dropped
			if ( x.map != null ) {
				Map<Collection.Key, Object> m = asMap();
				if ( !m.containsKey( key ) ) return NOT_FOUND;
				return m.remove( key );
			}
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) {
				if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) {
					Object removed = d[i * 2 + 1];
					// the shift invalidates every slot the sidecar holds; a miss shifts nothing and keeps it
				dropIndex( x );
				compactShifted( x, i, true );
				return removed;
				}
			}
			// a miss changes nothing, so concurrent readers stay valid
			return NOT_FOUND;
		}
		finally {
			unlock();
		}
	}

	/** Drop the index. A write that does not mirror itself into it would leave it describing pairs it no longer matches. */
	private static void dropIndex( Holder x ) {
		x.sidecar = null;
	}

	/**
	 * The order-preserving left shift over the hole at {@code index}: moves the tail left and publishes the
	 * vacated slot empty, gated on {@link #ARRAYCOPY_TAIL}. One body for both lanes — {@code synced} wraps
	 * the shared shift in the epoch/fence/release-store bookkeeping a published holder needs. The two call
	 * sites in {@link #removeBound} pass the constant; the JIT can fold the branch at each call site.
	 *
	 * <p>{@code synced = true} — a published holder: odd {@code EPOCH} + {@code storeStoreFence} before
	 * the shift, {@code ELEMENT.setRelease} in the loop, {@code COUNT.setRelease} + even {@code EPOCH}
	 * after the tail zeroing. {@code synced = false} — plain stores throughout; an unbound holder has no
	 * concurrent reader.
	 */
	private void compactShifted( Holder x, int index, boolean synced ) {
		long[] hs = x.hashes;
		Object[] d = x.data;
		int last = x.count - 1;
		int tail = last - index;
		int e = 0;
		if ( synced ) {
			e = x.epoch;
			// the odd epoch must be visible before the shift, as ArrayImpl.java:585-586
			EPOCH.setOpaque( x, e + 1 );
			VarHandle.storeStoreFence();
		}
	if ( tail >= ARRAYCOPY_TAIL ) {
			System.arraycopy( hs, index + 1, hs, index, tail );
			System.arraycopy( d, ( index + 1 ) * 2, d, index * 2, tail * 2 );
		} else {
			for ( int j = index; j < last; j++ ) {
				hs[j] = hs[j + 1];
				if ( synced ) {
					ELEMENT.setRelease( d, j * 2, d[j * 2 + 2] );
					ELEMENT.setRelease( d, j * 2 + 1, d[j * 2 + 3] );
				} else {
					d[j * 2] = d[j * 2 + 2];
					d[j * 2 + 1] = d[j * 2 + 3];
				}
			}
		}
		// null the vacated slots before publishing, or a deleted value is retained until a future append
		hs[last] = 0L;
		if ( synced ) {
			ELEMENT.setRelease( d, last * 2, null );
			ELEMENT.setRelease( d, last * 2 + 1, null );
			COUNT.setRelease( x, last );
			EPOCH.setRelease( x, e + 2 );
		} else {
			d[last * 2] = null;
			d[last * 2 + 1] = null;
			x.count = last;
		}
		}

	/** The map a converted holder delegates to: declaration order for the ordered type, concurrency otherwise. */
	private Map<Collection.Key, Object> newMap() {
		int cap = Math.max( 16, capacity() );
		if ( ordered ) return Collections.synchronizedMap( new LinkedHashMap<Collection.Key, Object>( cap ) );
		return MapFactory.getConcurrentMap( cap );
		}

	@Override
	public Map<Collection.Key, Object> asMap() {
		Map<Collection.Key, Object> existing = (Map<Collection.Key, Object>) h.map;
		if ( existing != null ) return existing;
		return convert( newMap() );
		}

	/**
	 * The op that genuinely needs a {@code java.util.Map}: copy the live pairs and publish a NEW holder.
	 * The old arrays are never cleared, so a reader that already loaded them finishes against a frozen
	 * snapshot rather than a dead array.
	 * 
	 * @return the map the struct delegates to from here on
	 */
	java.util.Map<Collection.Key, Object> convert( java.util.Map<Collection.Key, Object> map ) {
		Holder x = h;
		if ( x.map != null ) return (java.util.Map<Collection.Key, Object>) x.map;
		lock();
		try {
			x = h;
			if ( x.map != null ) return (java.util.Map<Collection.Key, Object>) x.map;
			int n = x.count;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) map.put( (Collection.Key) d[i * 2], d[i * 2 + 1] );
			h = new Holder( new Object[0], new long[0], 0, ( x.epoch + 2 ) & ~1, map );
			return map;
		}
		finally {
			unlock();
		}
		}

	/** Shallow copy into a fresh unbound holder: two array copies, insertion order preserved, no rehash. */
	KeyValueHolder copyTo( int capacity ) {
		Holder x = h;
		if ( x.map != null ) return null;
		int n = x.count;
		Object[] nd = new Object[Math.max( capacity, n ) * 2];
		long[] nh = new long[Math.max( capacity, n )];
		System.arraycopy( x.data, 0, nd, 0, n * 2 );
		System.arraycopy( x.hashes, 0, nh, 0, n );
		return new KeyValueHolder( nd, nh, n, type );
		}

	/** Write the value of an already-present key by slot index, which a template fill can do without a lookup. */
	void setValueAt( int index, Object value ) {
		h.sidecar = null;
		h.data[ index * 2 + 1 ] = value;
		}


	/**
	 * A holder built straight from a key/hash template: the allocation and the zeroing pass are never paid,
	 * because both arrays are sized to the template and filled in one step. Values are null by construction.
	 */
	static KeyValueHolder templateCopy( Collection.Key[] keys, long[] hashes, int n, int capacity, int type ) {
		Object[] nd = new Object[ capacity * 2 ];
		long[] nh = new long[ capacity ];
		for ( int i = 0; i < n; i++ ) nd[ i * 2 ] = keys[ i ];
		System.arraycopy( hashes, 0, nh, 0, n );
		return new KeyValueHolder( nd, nh, n, type );
		}

	private KeyValueHolder( Object[] data, long[] hashes, int count, int type ) {
		this.type = type;
		this.ordered = type == StructImpl.TYPE_KV_LINKED;
		this.floor = hashes.length;
		h = new Holder( data, hashes, count, 0, null );
		}

	/** Pool release. Only unbound scopes reach the pool, so {@code synced} is cleared here too. */
	void reset() {
		Holder x = h;
		x.sidecar = null;
		for ( int i = 0; i < x.count; i++ ) {
			x.hashes[i] = 0L;
			x.data[i * 2] = null;
			x.data[i * 2 + 1] = null;
		}
		x.count = 0;
		x.epoch = 0;
		synced = false;
		owner = null;
		holds = 0;
		viaLock = false;
		lock = null;
		}

	/**
	 * The target for a bulk fill: the current holder, presized to {@code neededCapacity}.
	 * {@code null} means "take the ordinary path", which is the answer for a synced holder, a converted
	 * one, and one another thread is writing to - the batch bypasses {@code owner}/{@code holds}/{@code viaLock},
	 * so handing out the arrays while someone else owns them would let two writers share a pair.
	 * A non-empty holder is refused too: the batch fills from slot 0 and publishes {@code count} at the
	 * end, so opening one on a populated struct would overwrite the front of the pair and orphan the
	 * entries past the new count. A caller that needs to merge into a populated struct uses {@code setEL}.
	 */
	Holder bulkHolder( int neededCapacity ) {
		if ( synced || h.map != null || owner != null || h.count != 0 ) return null;
		ensureCapacity( neededCapacity );
		return h;
		}

	/**
	 * Publish a blind fill. {@code count} is a plain store, which is only a sound publish because this holder is
	 * unpublished at entry - on a slow-lane fill {@code Batch.publishSlot} has already advanced {@code count} per slot,
	 * so the holder is observable throughout and the "nothing needs a fence" reading does not apply there.
	 * <p>
	 * The index publish is safe for the same reason {@code discardBulk} is: the reader side takes no acquire. The
	 * {@code releaseFence} below stops these stores drifting among themselves, but nothing on the unbound read path
	 * orders them against an observer - {@code get} takes no fence, and {@code getBound}'s {@code acquireFence} is the
	 * seqlock validate, not a publication acquire. What keeps it sound is the same contract as {@code discardBulk}:
	 * the holder is only readable by another thread after {@code setBind(true)}, and {@code bulkHolder} refuses a synced
	 * holder outright, so a holder reachable through {@code commitBulk} is a holder no other thread can legally read.
	 * Documented here because this is where the index is published, not on {@code discardBulk} alone.
	 */
	void commitBulk( Holder x, int newCount ) {
		if ( newCount < 0 || newCount > x.hashes.length ) throw new IndexOutOfBoundsException( "bulk fill wrote " + newCount + " entries into a holder of " + x.hashes.length );
		if ( h != x ) throw new IllegalStateException( "the scope holder was replaced during a bulk fill" );
		// built before count moves, so a reader that sees the new count also sees the index it describes; the release
		// fence publishes the slot array's contents, which the final-field freeze alone does not
		Index idx = ( INDEX_THRESHOLD > 0 && newCount >= INDEX_THRESHOLD ) ? Index.build( x.hashes, newCount ) : null;
		if ( idx != null ) VarHandle.releaseFence();
		x.sidecar = idx;
		x.count = newCount;
		}

	/**
	 * Distinctness over {@code hashes[0..n)}: a slot-indexed table, one compare and one store per entry.
	 * A 64-bit collision between two different keys reads as a duplicate and costs a rebuild, which is the
	 * safe direction - the fill is discarded rather than published with a key pair nobody can look up.
	 */
	boolean validateBulk( Holder x, int n ) {
		if ( h != x ) throw new IllegalStateException( "the scope holder was replaced during a bulk fill" );
		if ( n <= 1 ) return n == 0 || x.hashes[0] != 0L;
		long[] hs = x.hashes;
		long[] seen = new long[ Integer.highestOneBit( n ) << 2 ];
		int mask = seen.length - 1;
		for ( int i = 0; i < n; i++ ) {
			long hash = hs[i];
			if ( hash == 0L ) return false;
			int slot = (int) ( hash & mask );
			if ( seen[slot] == hash ) return false;
			seen[slot] = hash;
		}
		return true;
		}

	/**
	 * Throw a failed fill away and leave the holder genuinely empty. {@code count == 0} alone is not empty:
	 * every slot still holds a pair, so the next {@code put} would find no free slot and resize into a full
	 * array. The batch calls this on a duplicate so a caller can rebuild through {@code setEL} on the same
	 * struct, which is the only thing a scope that cannot reassign its own reference can do.
	 * <p>
	 * Single-threaded, and only on a holder nobody else can see. The clear-then-zero order is not a publication: a reader
	 * that reached {@code scanSmall} mid-clear can load {@code hashes[i]} while it still matches and {@code data[i*2]}
	 * after it was nulled, and no ordering of the stores below closes a window the reader opens across three independent
	 * array loads. That is safe only because it cannot happen - {@code setBind(true)} is Lucee's publication boundary and
	 * runs eagerly at every capture site, while {@code bulkHolder} refuses a synced holder outright, so a holder another
	 * thread can legally read is precisely one that never entered a bulk fill. A caller that hands an unbound holder to a
	 * foreign thread has broken that contract and owns the tear. Deliberately no fence here and none in {@code scanSmall}:
	 * taxing every unbound read to guard a {@code cfargument} cast-failure path is the wrong trade.
	 */
	void discardBulk( Holder x, int n ) {
		long[] hs = x.hashes;
		Object[] d = x.data;
		for ( int i = 0; i < n; i++ ) {
			hs[i] = 0L;
			d[i * 2] = null;
			d[i * 2 + 1] = null;
		}
		x.count = 0;
		x.sidecar = null;
		x.batch = null;
		}


	/** Raise the capacity to at least {@code cap}. The only place capacity grows outside a put. */
	@Override
	public void ensureCapacity( int cap ) {
		if ( cap <= h.hashes.length ) return;
		Holder x = h;
		resize( Math.max( cap, x.hashes.length * 2 ), x.count, x.epoch, x.map );
		}

	private void grow( int n ) {
		resize( Math.max( n * 2, floor ), n, 0, null );
		}

	/**
	 * Grow the pair. An unbound holder swaps the arrays inside the same {@code Holder}, nobody else has
	 * loaded it; a synced one gets a NEW holder so a reader already scanning the old arrays finishes
	 * against a frozen snapshot.
	 */
	private void resize( int newCap, int count, int epoch, Object map ) {
		Holder x = h;
		Object[] nd = new Object[newCap * 2];
		long[] nh = new long[newCap];
		System.arraycopy( x.data, 0, nd, 0, count * 2 );
		System.arraycopy( x.hashes, 0, nh, 0, count );
		if ( synced ) {
			h = new Holder( nd, nh, count, epoch, map );
			return;
		}
		x.data = nd;
		x.hashes = nh;
		x.count = count;
		x.sidecar = null;
		x.batch = null;
		}

	/** The converted holder's answer to {@code get( key )}: {@code NOT_FOUND} when the key is absent. */
	private Object mapRead( Map<Collection.Key, Object> m, Collection.Key key ) {
		Object v = m.getOrDefault( key, ABSENT );
		return v == ABSENT ? NOT_FOUND : v;
		}

	/** Positional value in {@code m}'s iteration order, walking under the map's monitor. */
	private Object positionIn( Map<Collection.Key, Object> m, int index ) {
		int i = 0;
		synchronized ( m ) {
			for ( Collection.Key k: m.keySet() ) {
				if ( i++ == index ) return m.get( k );
			}
		}
		return NOT_FOUND;
		}

	/** Positional key in {@code m}'s iteration order, or {@code NOT_FOUND} past the end. */
	private Object positionKeyIn( Map<Collection.Key, Object> m, int index ) {
		int i = 0;
		synchronized ( m ) {
			for ( Collection.Key k: m.keySet() ) {
				if ( i++ == index ) return k;
			}
		}
		return NOT_FOUND;
		}

	/** One positional key/value pair from {@code m}, false past the end. */
	private boolean pairIn( Map<Collection.Key, Object> m, int index, Object[] out ) {
		int i = 0;
		synchronized ( m ) {
			for ( Map.Entry<Collection.Key, Object> e: m.entrySet() ) {
				if ( i++ == index ) {
					out[ 0 ] = e.getKey();
					out[ 1 ] = e.getValue();
					return true;
				}
			}
		}
		return false;
		}

	/** The {@code keys( Key[] )} shape over a converted holder: reuse {@code dst} when it is big enough. */
	private Key[] keysFromMap( Map<Collection.Key, Object> m, Key[] dst ) {
		int n = m.size();
		Key[] out = dst.length < n ? new Key[ n ] : dst;
		int i = 0;
		synchronized ( m ) {
			for ( Collection.Key k : m.keySet() ) out[ i++ ] = k;
		}
		if ( out.length > n ) out[ n ] = null;
		return out;
		}

	private Object readUnderLock( Collection.Key key, long targetHash ) {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return mapRead( asMap(), key );
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) {
				if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) return d[i * 2 + 1];
			}
			return NOT_FOUND;
		}
		finally {
			unlock();
		}
		}

	private Object positionUnderLock( int index ) {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return positionIn( asMap(), index );
			if ( index >= x.count ) return NOT_FOUND;
			return x.data[index * 2 + 1];
		}
		finally {
			unlock();
		}
		}

	private Object keyUnderLock( int index ) {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return positionKeyIn( asMap(), index );
			if ( index >= x.count ) return NOT_FOUND;
			return x.data[index * 2];
		}
		finally {
			unlock();
		}
		}

	private boolean pairUnderLock( int index, Object[] out ) {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return pairIn( asMap(), index, out );
			if ( index >= x.count ) return false;
			out[ 0 ] = x.data[ index * 2 ];
			out[ 1 ] = x.data[ index * 2 + 1 ];
			return true;
		}
		finally {
			unlock();
		}
		}

	private Object[] keysUnderLock() {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return null;
			int n = x.count;
			if ( n == 0 ) return EMPTY_KEYS;
			Object[] out = new Collection.Key[n];
			for ( int i = 0; i < n; i++ ) out[i] = x.data[i * 2];
			return out;
		}
		finally {
			unlock();
		}
		}

	private Key[] keysUnderLock( Key[] dst ) {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return keysFromMap( asMap(), dst );
			int n = x.count;
			Key[] out = dst.length < n ? new Key[ n ] : dst;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) out[ i ] = (Key) d[ i * 2 ];
			if ( out.length > n ) out[ n ] = null;
			return out;
		}
		finally {
			unlock();
		}
		}

	void lock() {
		if ( !synced ) return;
		Thread t = Thread.currentThread();
		if ( owner == t ) {
			holds++;
			return;
		}
		if ( lock == null && OWNER.compareAndSet( this, null, t ) ) {
			holds = 1;
			return;
		}
		slowLock( t );
		}

	private void slowLock( Thread t ) {
		ReentrantLock l = lock;
		if ( l == null ) {
			for ( int i = 0; i < 64; i++ ) {
				Thread.onSpinWait();
				if ( owner == null && OWNER.compareAndSet( this, null, t ) ) {
					holds = 1;
					return;
				}
			}
			l = new ReentrantLock();
			if ( !LOCK.compareAndSet( this, null, l ) ) l = lock;
		}
		l.lock();
		int spins = 0;
		while ( !OWNER.compareAndSet( this, null, t ) ) {
			if ( ++spins < 1024 ) Thread.onSpinWait();
			else Thread.yield();
		}
		holds = 1;
		viaLock = true;
		}

	void unlock() {
		if ( !synced ) return;
		if ( --holds > 0 ) return;
		boolean rl = viaLock;
		viaLock = false;
		OWNER.setRelease( this, null );
		if ( rl ) lock.unlock();
		}

	@Override
	public boolean containsKey( Collection.Key key ) {
		return get( key ) != NOT_FOUND;
		}

	@Override
	public Key firstKey() {
		if ( isConverted() ) {
			Map<Collection.Key, Object> m = asMap();
			synchronized ( m ) {
				Iterator<Collection.Key> it = m.keySet().iterator();
				return it.hasNext() ? it.next() : null;
			}
		}
		Object key = getAtKey( 0 );
		return key == NOT_FOUND ? null : (Key) key;
		}

	@Override
	public Key lastKey() {
		if ( isConverted() ) {
			Map<Collection.Key, Object> m = asMap();
			Key last = null;
			synchronized ( m ) {
				for ( Iterator<Collection.Key> it = m.keySet().iterator(); it.hasNext(); ) last = (Key) it.next();
			}
			return last;
		}
		Object key = getAtKey( size() - 1 );
		return key == NOT_FOUND ? null : (Key) key;
		}

	@Override
	public void clear() {
		if ( isConverted() ) {
			asMap().clear();
			return;
		}
		reset();
		}

	@Override
	public Iterator<Key> keyIterator() {
		if ( isConverted() ) return ordered ? new SnapshotKeyIterator( new Snapshot( asMap() ) ) : asMap().keySet().iterator();
		return new LiveKeyIterator();
		}

	@Override
	public Iterator<Map.Entry<Key, Object>> entryIterator() {
		if ( isConverted() ) return ordered ? new SnapshotEntryIterator( new Snapshot( asMap() ) ) : asMap().entrySet().iterator();
		return new LiveEntryIterator();
		}

	@Override
	public Iterator<Object> valueIterator() {
		if ( isConverted() ) return ordered ? new SnapshotValueIterator( new Snapshot( asMap() ) ) : asMap().values().iterator();
		return new LiveValueIterator();
		}

	@Override
	public boolean sync() {
		if ( isConverted() ) return false;
		bind();
		return true;
		}

	@Override
	public int syncType() {
		return type;
		}

	@Override
	public boolean ordered() {
		return ordered;
		}

	/** One validated point read per step, so a compaction mid-walk continues rather than throwing. */
	private final class LiveKeyIterator implements Iterator<Key> {
		private int index;

		@Override
		public boolean hasNext() {
			return getAtKey( index ) != NOT_FOUND;
		}

		@Override
		public Key next() {
			Object key = getAtKey( index );
			if ( key == NOT_FOUND ) throw new NoSuchElementException();
			index++;
			return (Key) key;
		}
		}

	private final class LiveValueIterator implements Iterator<Object> {
		private int index;

		@Override
		public boolean hasNext() {
			return getAt( index ) != NOT_FOUND;
		}

		@Override
		public Object next() {
			Object value = getAt( index );
			if ( value == NOT_FOUND ) throw new NoSuchElementException();
			index++;
			return value;
		}
		}

	/** One validated read per step, and one {@code Entry} reused across the walk. */
	private final class LiveEntryIterator implements Iterator<Map.Entry<Key, Object>> {
		private int index;
		private final Object[] out = new Object[ 2 ];
		private final LiveEntry entry = new LiveEntry();
		private boolean peeked;

		@Override
		public boolean hasNext() {
			if ( !peeked ) peeked = getAtPair( index, out );
			return peeked;
		}

		@Override
		public Map.Entry<Key, Object> next() {
			if ( !peeked && !getAtPair( index, out ) ) throw new NoSuchElementException();
			entry.set( (Key) out[ 0 ], out[ 1 ] );
			peeked = false;
			index++;
			return entry;
		}
		}

	private static final class LiveEntry implements Map.Entry<Key, Object> {
		private Key key;
		private Object value;

		void set( Key key, Object value ) {
			this.key = key;
			this.value = value;
		}

		@Override
		public Key getKey() {
			return key;
		}

		@Override
		public Object getValue() {
			return value;
		}

		@Override
		public Object setValue( Object value ) {
			Object old = this.value;
			this.value = value;
			return old;
		}

		@Override
		public boolean equals( Object obj ) {
			if ( !(obj instanceof Map.Entry) ) return false;
			Map.Entry<?, ?> other = (Map.Entry<?, ?>) obj;
			return key.equals( other.getKey() ) && java.util.Objects.equals( value, other.getValue() );
		}

		@Override
		public int hashCode() {
			return key.hashCode() ^ (value == null ? 0 : value.hashCode());
		}
		}

	// ---- converted iteration ----
	// An ordered converted holder answers through a {@code synchronizedMap(LinkedHashMap)}. Its iterators are
	// only safe while the caller holds the monitor, and a synced scope can be mutated by an unrelated thread
	// mid-walk, so the ordered path copies the pairs under the monitor and walks the copy. An unordered
	// converted holder already has a concurrent map, so it keeps handing out the live view.
	private static final class Snapshot {
		private final Key[] keys;
		private final Object[] vals;
		private final Map<Collection.Key, Object> m;

		Snapshot( Map<Collection.Key, Object> m ) {
			this.m = m;
			int i = 0;
			int n;
			// size() is taken inside the monitor: an insert between size() and the lock would size the
			// arrays short of the entries the walk below then copies
			synchronized ( m ) {
				n = m.size();
				this.keys = new Key[ n ];
				this.vals = new Object[ n ];
				for ( Map.Entry<Collection.Key, Object> e: m.entrySet() ) {
					this.keys[ i ] = (Key) e.getKey();
					this.vals[ i ] = e.getValue();
					i++;
				}
			}
		}
		}

	/** The deleted key goes back to the map, not to the snapshot. */
	private static final class SnapshotKeyIterator implements Iterator<Key> {
		private final Snapshot s;
		private int index;
		private int last = -1;

		SnapshotKeyIterator( Snapshot s ) {
			this.s = s;
		}

		@Override
		public boolean hasNext() {
			return index < s.keys.length;
		}

		@Override
		public Key next() {
			if ( index >= s.keys.length ) throw new NoSuchElementException();
			last = index++;
			return s.keys[ last ];
		}

		@Override
		public void remove() {
			if ( last < 0 ) throw new IllegalStateException();
			Collection.Key key = s.keys[ last ];
			last = -1;
			synchronized ( s.m ) {
				s.m.remove( key );
			}
		}
		}

	private static final class SnapshotValueIterator implements Iterator<Object> {
		private final Snapshot s;
		private int index;
		private int last = -1;

		SnapshotValueIterator( Snapshot s ) {
			this.s = s;
		}

		@Override
		public boolean hasNext() {
			return index < s.keys.length;
		}

		@Override
		public Object next() {
			if ( index >= s.keys.length ) throw new NoSuchElementException();
			last = index++;
			return s.vals[ last ];
		}

		@Override
		public void remove() {
			if ( last < 0 ) throw new IllegalStateException();
			Collection.Key key = s.keys[ last ];
			last = -1;
			synchronized ( s.m ) {
				s.m.remove( key );
			}
		}
		}

	private static final class SnapshotEntryIterator implements Iterator<Map.Entry<Key, Object>> {
		private final Snapshot s;
		private final LiveEntry entry = new LiveEntry();
		private int index;
		private int last = -1;

		SnapshotEntryIterator( Snapshot s ) {
			this.s = s;
		}

		@Override
		public boolean hasNext() {
			return index < s.keys.length;
		}

		@Override
		public Map.Entry<Key, Object> next() {
			if ( index >= s.keys.length ) throw new NoSuchElementException();
			last = index++;
			entry.set( s.keys[ last ], s.vals[ last ] );
			return entry;
		}

		@Override
		public void remove() {
			if ( last < 0 ) throw new IllegalStateException();
			Collection.Key key = s.keys[ last ];
			last = -1;
			synchronized ( s.m ) {
				s.m.remove( key );
			}
		}
		}
}
