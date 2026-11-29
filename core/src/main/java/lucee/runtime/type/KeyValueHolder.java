package lucee.runtime.type;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.locks.ReentrantLock;

import lucee.commons.collection.MapFactory;
import lucee.runtime.type.Collection.Key;

/**
 * Array-backed key-value storage for a scope that never migrates into a map. Pairs live in a
 * contiguous {@code Object[]} at stride 2 with a parallel {@code long[]} of 64-bit key hashes, so a
 * lookup is a vectorized hash comparison instead of a {@code LinkedHashMap} node walk, and
 * {@code setBind(true)} is a flag flip rather than a convert-and-wrap.
 * Two modes, mirroring {@code ArrayImpl.sync} (ArrayImpl.java:124):
 * <ul>
 * <li>{@code !published} - plain array reads and writes, no fence, no lock.</li>
 * <li>{@code published} - lock-free validated reads, lazy-locked seqlock writes and deletes.</li>
 * </ul>
 * Deletes compact the live pairs instead of tombstoning, because {@code ArgumentImpl.getE(int)}
 * indexes positions directly and a gap would silently return the wrong argument.
 */
final class KeyValueHolder implements KVBackend {

	static final Object NOT_FOUND = KVBackend.NOT_FOUND;

	static final class Holder {
		// mutable while unpublished: a request-local holder grows into the same snapshot, a published one is replaced
		Object[] data;
		long[] hashes;
		final Object map;				// null until converted
		volatile int count;
		volatile int epoch;				// even = stable, odd = a write is in flight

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

	private final int type;
	// construction-time verdict: asMap() needs it after conversion, when only the map is left
	private final boolean ordered;
	private volatile Holder h;
	private volatile boolean published;
	// lazy writer lock, lifted from ArrayImpl.java:120-124. The thin CAS claims owner before the lock is
	// touched, viaLock records the inflation, and OWNER.setRelease runs before lock.unlock() so the
	// handoff to the next writer is visible.
	private volatile Thread owner;
	private volatile int holds;
	private volatile boolean viaLock;
	private volatile ReentrantLock lock;
	// Growth floor: a presized holder doubles from its own capacity, a lazy one gets 8 slots on its first put.
	private final int floor;

	KeyValueHolder( int type, int capacity ) {
		this.type = type;
		this.ordered = type == StructImpl.TYPE_KV_LINKED;
		this.floor = (capacity > 0) ? capacity : 8;
		h = new Holder( new Object[capacity * 2], new long[capacity], 0, 0, null );
	}

	/** {@code setBind(true)}. The volatile write is the release that publishes plain stores made before it. */
	void publish() {
		VarHandle.releaseFence();
		published = true;
	}

	boolean isPublished() {
		return published;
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

	/**
	 * Block-early-exit hash scan: the first 64 hashes resolve inside one vector register, and only a
	 * miss past the first block walks the rest. Counted reduction with no early exit or call so C2
	 * SuperWord auto-vectorizes it (vpcmpeqq on Zen 5 / cmeq on ARM).
	 * 
	 * @return bitmask of matching indices in [0, min(n,64)), plus a linear pass past 64
	 */
	private static boolean matches( long[] hashes, Object[] data, int n, long targetHash, Object key ) {
		int limit = n < 64 ? n : 64;
		long mask = 0L;
		for ( int i = 0; i < limit; i++ ) {
			mask |= ( hashes[i] == targetHash ) ? ( 1L << i ) : 0L;
		}
		while ( mask != 0L ) {
			int idx = Long.numberOfTrailingZeros( mask );
			if ( key.equals( data[idx * 2] ) ) return true;
			mask &= mask - 1L;
		}
		for ( int i = 64; i < n; i++ ) {
			if ( hashes[i] == targetHash && key.equals( data[i * 2] ) ) return true;
		}
		return false;
	}

	/** @return the value for the key, or {@code NOT_FOUND}; a converted holder also answers NOT_FOUND */
	@Override
	public Object get( Collection.Key key ) {
		Holder x = h;
		if ( x.map != null ) {
			Map<Collection.Key, Object> m = asMap();
			if ( !m.containsKey( key ) ) return NOT_FOUND;
			return m.get( key );
		}
		long targetHash = key.hash();
		if ( !published ) {
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) {
				if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) return d[i * 2 + 1];
			}
			return NOT_FOUND;
		}
		return getBound( x, key, targetHash );
	}

	/** The published seqlock read: validated scan, retry on a torn epoch, lock as the last resort. */
	private Object getBound( Holder x, Collection.Key key, long targetHash ) {
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return null;
			int e = x.epoch;
			if ( ( e & 1 ) != 0 ) {
				Thread.onSpinWait();
				continue;
			}
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			Object found = NOT_FOUND;
			int limit = n < 64 ? n : 64;
			long mask = 0L;
			for ( int i = 0; i < limit; i++ ) {
				mask |= ( hs[i] == targetHash ) ? ( 1L << i ) : 0L;
			}
			while ( mask != 0L ) {
				int idx = Long.numberOfTrailingZeros( mask );
				Object k = ELEMENT.getAcquire( d, idx * 2 );
				if ( key.equals( k ) ) {
					found = ELEMENT.getAcquire( d, idx * 2 + 1 );
					break;
				}
				mask &= mask - 1L;
			}
			if ( found == NOT_FOUND && n > 64 ) {
				for ( int i = 64; i < n; i++ ) {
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

	/** {@code ArgumentImpl.getE(int)} - 0-based positional into the declaration order. */
	@Override
	public Object getAt( int index ) {
		Holder x = h;
		if ( x.map != null ) {
			int i = 0;
			for ( Collection.Key k: asMap().keySet() ) {
				if ( i++ == index ) return asMap().get( k );
			}
			return NOT_FOUND;
		}
		if ( index < 0 ) return NOT_FOUND;
		if ( !published ) {
			if ( index >= x.count ) return NOT_FOUND;
			return x.data[index * 2 + 1];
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

	/** Validated positional key, for a live iterator step. */
	Object getAtKey( int index ) {
		Holder x = h;
		if ( x.map != null ) return null;
		if ( index < 0 ) return NOT_FOUND;
		if ( !published ) {
			if ( index >= x.count ) return NOT_FOUND;
			return x.data[index * 2];
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return null;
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
	 * false when the index is past {@code count}. A shifted key never pairs an unshifted value.
	 */
	boolean getAtPair( int index, Object[] out ) {
		Holder x = h;
		if ( x.map != null ) return false;
		if ( index < 0 ) return false;
		if ( !published ) {
			if ( index >= x.count ) return false;
			out[ 0 ] = x.data[ index * 2 ];
			out[ 1 ] = x.data[ index * 2 + 1 ];
			return true;
		}
		for ( int spin = 0; spin < 64; spin++ ) {
			x = h;
			if ( x.map != null ) return false;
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

	/** @return the keys in declaration order, or null when the holder has converted */
	@Override
	public Key[] keys() {
		Object[] keys = rawKeys();
		if ( keys != null ) return (Key[]) keys;
		Map<Collection.Key, Object> m = asMap();
		return (Key[]) m.keySet().toArray( new Key[m.size()] );
	}

	/** @return the keys in declaration order, or null when the holder has converted */
	private Object[] rawKeys() {
		Holder x = h;
		if ( x.map != null ) return null;
		if ( !published ) {
			int n = x.count;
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
		if ( !published ) {
			Holder x = h;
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

	/** Growth of a bound holder: the new pair carries the appended entry, released before {@code count}. */
	private void growBound( Holder x, int n, Collection.Key key, long targetHash, Object value ) {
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
		if ( !published ) {
			Holder x = h;
			int n = x.count;
			long[] hs = x.hashes;
			Object[] d = x.data;
			for ( int i = 0; i < n; i++ ) {
				if ( hs[i] == targetHash && key.equals( d[i * 2] ) ) {
					Object removed = d[i * 2 + 1];
					compact( x, i, n );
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
					int e = x.epoch;
					// the odd epoch must be visible before the shift, as ArrayImpl.java:585-586
					EPOCH.setOpaque( x, e + 1 );
					VarHandle.storeStoreFence();
					int last = n - 1;
					for ( int j = i; j < last; j++ ) {
						hs[j] = hs[j + 1];
						ELEMENT.setRelease( d, j * 2, d[j * 2 + 2] );
						ELEMENT.setRelease( d, j * 2 + 1, d[j * 2 + 3] );
					}
					// null the vacated slots before publishing the even epoch, or a deleted value is
					// retained in data[] until a future append overwrites it
					hs[last] = 0L;
					ELEMENT.setRelease( d, last * 2, null );
					ELEMENT.setRelease( d, last * 2 + 1, null );
					COUNT.setRelease( x, last );
					EPOCH.setRelease( x, e + 2 );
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

	private void compact( Holder x, int index, int n ) {
		long[] hs = x.hashes;
		Object[] d = x.data;
		int last = n - 1;
		for ( int j = index; j < last; j++ ) {
			hs[j] = hs[j + 1];
			d[j * 2] = d[j * 2 + 2];
			d[j * 2 + 1] = d[j * 2 + 3];
		}
		hs[last] = 0L;
		d[last * 2] = null;
		d[last * 2 + 1] = null;
		x.count = last;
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

	private KeyValueHolder( Object[] data, long[] hashes, int count, int type ) {
		this.type = type;
		this.ordered = type == StructImpl.TYPE_KV_LINKED;
		this.floor = hashes.length;
		h = new Holder( data, hashes, count, 0, null );
	}

	/** Pool release. Only unbound scopes reach the pool, so {@code published} is cleared here too. */
	void reset() {
		Holder x = h;
		for ( int i = 0; i < x.count; i++ ) {
			x.hashes[i] = 0L;
			x.data[i * 2] = null;
			x.data[i * 2 + 1] = null;
		}
		x.count = 0;
		x.epoch = 0;
		published = false;
		owner = null;
		holds = 0;
		viaLock = false;
		lock = null;
	}

	/** Raise the capacity to at least {@code cap}. The only place capacity grows outside a put. */
	@Override
	public void ensureCapacity( int cap ) {
		if ( cap <= h.hashes.length ) return;
		Holder x = h;
		resize( Math.max( cap, x.hashes.length * 2 ), x.count, x.epoch, x.map );
	}

	/** Slots currently available; sizes the map a conversion builds. */
	int capacity() {
		return h.hashes.length;
	}

	private void grow( int n ) {
		resize( Math.max( n * 2, floor ), n, 0, null );
	}

	/**
	 * Grow the pair. An unpublished holder swaps the arrays inside the same {@code Holder}, nobody else has
	 * loaded it; a published one gets a NEW holder so a reader already scanning the old arrays finishes
	 * against a frozen snapshot.
	 */
	private void resize( int newCap, int count, int epoch, Object map ) {
		Holder x = h;
		Object[] nd = new Object[newCap * 2];
		long[] nh = new long[newCap];
		System.arraycopy( x.data, 0, nd, 0, count * 2 );
		System.arraycopy( x.hashes, 0, nh, 0, count );
		if ( published ) {
			h = new Holder( nd, nh, count, epoch, map );
			return;
		}
		x.data = nd;
		x.hashes = nh;
		x.count = count;
	}

	private Object readUnderLock( Collection.Key key, long targetHash ) {
		lock();
		try {
			Holder x = h;
			if ( x.map != null ) return null;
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
			if ( x.map != null ) return null;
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
			if ( x.map != null ) return null;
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
			if ( x.map != null || index >= x.count ) return false;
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
			Object[] out = new Collection.Key[n];
			for ( int i = 0; i < n; i++ ) out[i] = x.data[i * 2];
			return out;
		}
		finally {
			unlock();
		}
	}

	void lock() {
		if ( !published ) return;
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
		if ( !published ) return;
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
			Iterator<Collection.Key> it = asMap().keySet().iterator();
			return it.hasNext() ? it.next() : null;
		}
		Object key = getAtKey( 0 );
		return key == NOT_FOUND ? null : (Key) key;
	}

	@Override
	public Key lastKey() {
		if ( isConverted() ) {
			Key last = null;
			for ( Iterator<Collection.Key> it = asMap().keySet().iterator(); it.hasNext(); ) last = it.next();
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
		if ( isConverted() ) return asMap().keySet().iterator();
		return new LiveKeyIterator();
	}

	@Override
	public Iterator<Map.Entry<Key, Object>> entryIterator() {
		if ( isConverted() ) return asMap().entrySet().iterator();
		return new LiveEntryIterator();
	}

	@Override
	public Iterator<Object> valueIterator() {
		if ( isConverted() ) return asMap().values().iterator();
		return new LiveValueIterator();
	}

	@Override
	public boolean sync() {
		if ( isConverted() ) return false;
		publish();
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
}
