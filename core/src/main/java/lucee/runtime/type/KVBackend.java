package lucee.runtime.type;

import java.util.Iterator;
import java.util.Map;

import lucee.runtime.type.Collection.Key;
/**
 * Storage seam for {@code StructImpl}. Two implementations only, so the hot calls stay inside C2's
 * bimorphic inline cache; a third implementation makes every call site megamorphic at once.
 * A backend owns its storage and answers the capability questions itself, so nothing outside
 * {@code StructImpl} compares {@code TYPE_*} ints or sniffs the backing object.
 */
interface KVBackend {

	/** the absent-value marker every implementation returns from {@code get()} / {@code remove()} */
	Object NOT_FOUND = new Object();

	Object get( Key key );

	void put( Key key, Object value );

	Object remove( Key key );

	boolean containsKey( Key key );

	int size();

	Key[] keys();

	/** first key in iteration order without copying, null when empty */
	Key firstKey();

	/** last key in iteration order without copying, null when empty */
	Key lastKey();
	void clear();

	/** Raise the backing capacity to at least {@code capacity}. A no-op on the map backend. */
	void ensureCapacity( int capacity );

	Iterator<Key> keyIterator();

	Iterator<Map.Entry<Key, Object>> entryIterator();

	Iterator<Object> valueIterator();

	/** 0-based positional read, for {@code ArgumentImpl.getE(int)} */
	Object getAt( int index );

	/** the one-way conversion boundary; converts if the backend is holder-backed */
	Map<Key, Object> asMap();

	/** publication. On a holder it publishes the array; on a map it converts then wraps. */
	boolean sync();

	/** the type to record after sync(), so a published holder keeps its own verdict */
	int syncType();
	boolean ordered();

	/** shallow copy into a fresh backend; a converted holder copies as a map */
	KVBackend copy();

	boolean isConverted();
}
