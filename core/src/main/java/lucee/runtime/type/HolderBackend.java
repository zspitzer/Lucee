package lucee.runtime.type;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;


import lucee.commons.collection.MapFactory;
import lucee.runtime.type.Collection.Key;
/**
 * Holder-backed storage. Never becomes a map until an operation genuinely needs one, at which point
 * it builds the map its type asks for and delegates thereafter, without changing backend identity.
 */
final class HolderBackend implements KVBackend {

	private final KeyValueHolder holder;
	private final int type;
	private final boolean ordered;

	HolderBackend( int type, int capacity ) {
		this( type, capacity, null );
	}

	HolderBackend( int type, int capacity, String kind ) {
		this.holder = new KeyValueHolder( capacity, kind );
		this.type = type;
		this.ordered = type == StructImpl.TYPE_KV_LINKED;
	}

	/** SPIKE ONLY: forward the owning scope or struct name to the holder's capacity sites. */
	public void setKind( String kind ) {
		holder.setKind( kind );
	}

	HolderBackend( KeyValueHolder holder, int type ) {
		this.holder = holder;
		this.type = type;
		this.ordered = type == StructImpl.TYPE_KV_LINKED;
	}

	/** A published holder keeps its own verdict; publication changes nothing about ordering. */
	public int syncType() {
		return type;
	}

	public Object get( Key key ) {
		if ( holder.isConverted() ) {
			Map<Key, Object> map = map();
			if ( !map.containsKey( key ) ) return KeyValueHolder.NOT_FOUND;
			return map.get( key );
		}
		return holder.get( key );
	}

	public void put( Key key, Object value ) {
		if ( holder.put( key, value ) ) map().put( key, value );
	}

	public Object remove( Key key ) {
		if ( holder.isConverted() ) {
			Map<Key, Object> map = map();
			if ( !map.containsKey( key ) ) return KeyValueHolder.NOT_FOUND;
			return map.remove( key );
		}
		Object v = holder.get( key );
		if ( v == KeyValueHolder.NOT_FOUND ) return KeyValueHolder.NOT_FOUND;
		holder.remove( key );
		return v;
	}

	public boolean containsKey( Key key ) {
		Object v = get( key );
		return v != KeyValueHolder.NOT_FOUND;
	}

	public int size() {
		return holder.size();
	}

	public Key[] keys() {
		Object[] keys = holder.keys();
		if ( keys != null ) return (Key[]) keys;
		return map().keySet().toArray( new Key[map().size()] );
	}

	public Key firstKey() {
		if ( holder.isConverted() ) {
			Iterator<Key> it = map().keySet().iterator();
			return it.hasNext() ? it.next() : null;
		}
		Object key = holder.getAtKey( 0 );
		return key == KeyValueHolder.NOT_FOUND ? null : (Key) key;
	}

	public Key lastKey() {
		if ( holder.isConverted() ) {
			Key last = null;
			for ( Iterator<Key> it = map().keySet().iterator(); it.hasNext(); ) last = it.next();
			return last;
		}
		Object key = holder.getAtKey( holder.size() - 1 );
		return key == KeyValueHolder.NOT_FOUND ? null : (Key) key;
	}

	public void clear() {
		if ( holder.isConverted() ) {
			map().clear();
			return;
		}
		holder.reset();
	}

	@Override
	public void ensureCapacity( int capacity ) {
		holder.ensureCapacity( capacity );
	}

	public Iterator<Key> keyIterator() {
		if ( holder.isConverted() ) return map().keySet().iterator();
		return new LiveKeyIterator();
	}

	public Iterator<Map.Entry<Key, Object>> entryIterator() {
		if ( holder.isConverted() ) return map().entrySet().iterator();
		return new LiveEntryIterator();
	}

	public Iterator<Object> valueIterator() {
		if ( holder.isConverted() ) return map().values().iterator();
		return new LiveValueIterator();
	}

	public Object getAt( int index ) {
		if ( holder.isConverted() ) {
			int i = 0;
			for ( Key key: map().keySet() ) {
				if ( i++ == index ) return map().get( key );
			}
			return KeyValueHolder.NOT_FOUND;
		}
		return holder.getAt( index );
	}

	public Map<Key, Object> map() {
		return (Map<Key, Object>) holder.map();
	}

	public Map<Key, Object> asMap() {
		Map<Key, Object> existing = (Map<Key, Object>) holder.map();
		if ( existing != null ) return existing;
		return holder.convert( newMap() );
	}
	/** The map a converted holder delegates to: declaration order for the ordered type, concurrency otherwise. */
	private Map<Key, Object> newMap() {
		int cap = Math.max( 16, holder.capacity() );
		if ( ordered ) return Collections.synchronizedMap( new LinkedHashMap<Key, Object>( cap ) );
		return MapFactory.getConcurrentMap( cap );
	}

	public boolean sync() {
		if ( holder.isConverted() ) return false;
		holder.publish();
		return true;
	}

	public boolean ordered() {
		return ordered;
	}

	public boolean isConverted() {
		return holder.isConverted();
	}

	KVBackend copy() {
		KeyValueHolder copy = holder.copyTo( holder.size() );
		if ( copy == null ) return new MapBackend( asMap(), ordered );
		return new HolderBackend( copy, type );
	}

	/** One validated point read per step, so a compaction mid-walk continues rather than throwing. */
	private final class LiveKeyIterator implements Iterator<Key> {
		private int index;

		@Override
		public boolean hasNext() {
			return holder.getAtKey( index ) != KeyValueHolder.NOT_FOUND;
		}

		@Override
		public Key next() {
			Object key = holder.getAtKey( index );
			if ( key == KeyValueHolder.NOT_FOUND ) throw new NoSuchElementException();
			index++;
			return (Key) key;
		}
	}

	private final class LiveValueIterator implements Iterator<Object> {
		private int index;

		@Override
		public boolean hasNext() {
			return holder.getAt( index ) != KeyValueHolder.NOT_FOUND;
		}

		@Override
		public Object next() {
			Object value = holder.getAt( index );
			if ( value == KeyValueHolder.NOT_FOUND ) throw new NoSuchElementException();
			index++;
			return value;
		}
	}

	/** One validated read per step, and one {@code Entry} reused across the walk. */
	private final class LiveEntryIterator implements Iterator<Map.Entry<Key, Object>> {
		private int index;
		private final Object[] out = new Object[ 2 ];
		private final Entry entry = new Entry();
		private boolean peeked;

		@Override
		public boolean hasNext() {
			if ( !peeked ) peeked = holder.getAtPair( index, out );
			return peeked;
		}

		@Override
		public Map.Entry<Key, Object> next() {
			if ( !peeked && !holder.getAtPair( index, out ) ) throw new NoSuchElementException();
			entry.set( (Key) out[ 0 ], out[ 1 ] );
			peeked = false;
			index++;
			return entry;
		}
	}

	private static final class Entry implements Map.Entry<Key, Object> {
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
			return key.hashCode() ^ ( value == null ? 0 : value.hashCode() );
		}
	}
}
