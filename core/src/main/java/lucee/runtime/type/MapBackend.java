package lucee.runtime.type;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

import lucee.commons.collection.AccessOrderLimitedSizeMap;
import lucee.commons.collection.MapFactory;
import lucee.commons.collection.RefMap;
import lucee.commons.collection.RefMap.ReferenceType;

import lucee.runtime.type.Collection.Key;

/**
 * Map-backed storage — the fallback arm, and what every struct that isn't holder-backed uses. The
 * map type comes from the ordered verdict, once, in the constructor: linked for ordered storage,
 * plain or concurrent for unordered. Eviction types stay here permanently, because a read that
 * mutates is not a lock-free read.
 */
final class MapBackend implements KVBackend {

	private Map<Key, Object> map;
	private final int type;
	private final boolean ordered;
	private boolean synced;

	MapBackend( Map<Key, Object> map, boolean ordered ) {
		this.map = map;
		this.type = ordered ? StructImpl.TYPE_LINKED_NOT_SYNC : StructImpl.TYPE_REGULAR;
		this.ordered = ordered;
	}

	MapBackend( int type, int capacity ) {
		this.type = type;
		this.ordered = type == StructImpl.TYPE_LINKED || type == StructImpl.TYPE_LINKED_NOT_SYNC
				|| type == StructImpl.TYPE_LINKED_CASESENSITIVE;
		if ( type == StructImpl.TYPE_LINKED ) {
			this.map = Collections.synchronizedMap( new LinkedHashMap<Key, Object>( capacity ) );
		}
		else if ( type == StructImpl.TYPE_LINKED_NOT_SYNC || type == StructImpl.TYPE_LINKED_CASESENSITIVE ) {
			this.map = new LinkedHashMap<Key, Object>( capacity );
		}
		else if ( type == StructImpl.TYPE_SYNC ) {
			this.map = MapFactory.getConcurrentMap( capacity );
		}
		else if ( type == StructImpl.TYPE_SOFT ) {
			this.map = Collections.synchronizedMap( new RefMap<Key, Object>( ReferenceType.SOFT, capacity, 0.75f ) );
		}
		else if ( type == StructImpl.TYPE_MAX ) {
			this.map = Collections.synchronizedMap( new AccessOrderLimitedSizeMap<Key, Object>( capacity, capacity ) );
		}
		else if ( type == StructImpl.TYPE_WEAKED ) {
			this.map = Collections.synchronizedMap( new WeakHashMap<Key, Object>( capacity ) );
		}
		else {
			this.map = new HashMap<Key, Object>( capacity );
		}
	}

	public Object get( Key key ) {
		Object v = map.get( key );
		return v == null && !map.containsKey( key ) ? KVBackend.NOT_FOUND : v;
	}

	public void put( Key key, Object value ) {
		map.put( key, value );
	}

	public Object remove( Key key ) {
		if ( !map.containsKey( key ) ) return KVBackend.NOT_FOUND;
		return map.remove( key );
	}

	public boolean containsKey( Key key ) {
		return map.containsKey( key );
	}

	public int size() {
		return map.size();
	}

	public Key[] keys() {
		return map.keySet().toArray( new Key[map.size()] );
	}

	public Key firstKey() {
		Iterator<Key> it = map.keySet().iterator();
		return it.hasNext() ? it.next() : null;
	}

	public Key lastKey() {
		Key last = null;
		for ( Iterator<Key> it = map.keySet().iterator(); it.hasNext(); ) last = it.next();
		return last;
	}

	public void clear() {
		map.clear();
	}

	@Override
	public void ensureCapacity( int capacity ) {
		// HashMap sizes its table on put by the load factor; nothing to pre-size.
	}

	public Iterator<Key> keyIterator() {
		return map.keySet().iterator();
	}

	public Iterator<Map.Entry<Key, Object>> entryIterator() {
		return map.entrySet().iterator();
	}

	public Iterator<Object> valueIterator() {
		return map.values().iterator();
	}

	public Object getAt( int index ) {
		int i = 0;
		for ( Key key: map.keySet() ) {
			if ( i++ == index ) return map.get( key );
		}
		return KVBackend.NOT_FOUND;
	}

	public Map<Key, Object> asMap() {
		return map;
	}

	/** Today's convert-then-wrap: a linked map stays linked, the order verdict survives the wrap. */
	public boolean sync() {
		if ( synced ) return false;
		synced = true;
		if ( map.isEmpty() ) {
			map = MapFactory.getConcurrentMap( 4 );
			return true;
		}
		map = Collections.synchronizedMap( map );
		return true;
	}

	/** A wrapped map reports linked when it kept its order, sync when it did not. */
	public int syncType() {
		return ordered ? StructImpl.TYPE_LINKED : StructImpl.TYPE_SYNC;
	}

	public boolean ordered() {
		return ordered;
	}

	public boolean isConverted() {
		return false;
	}

	@Override
	public KVBackend copy() {
		MapBackend copy = new MapBackend( type, Math.max( 16, map.size() ) );
		copy.map.putAll( map );
		return copy;
	}
}
