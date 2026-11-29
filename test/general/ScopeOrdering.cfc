component extends="org.lucee.cfml.test.LuceeTestCase" {

	// Backend-agnostic scope pins. These document CFML-visible behaviour as it is today, so they have to pass
	// whatever backs the scope: today's synchronized LinkedHashMap, and a key-value backend behind the bindarray
	// flag. Nothing here names the storage.

	function run( testResults, testBox ) {

		describe( title = "Declaration order of an arguments scope", body = function() {

			it( title = "arguments iterates in declaration order and every view agrees", body = function( currentSpec ) {
				var res = ordered( "one", "two", "three" );
				assertEquals( "a,b,c", res.keyList );
				assertEquals( ["a", "b", "c"], res.keyArray );
				assertEquals( ["a", "b", "c"], res.forIn );
				assertEquals( 3, res.count );
			});

			it( title = "an arguments scope answers unordered, and its metadata has no ordered key", body = function( currentSpec ) {
				var res = ordered( "one", "two", "three" );
				assertEquals( true, res.isOrdered );
				// scope metadata carries type/class/name/datatype, but not ordered
				assertEquals( false, res.hasOrderedKey );
				assertEquals( true, res.hasTypeKey );
			});

			it( title = "structKeyFirst / structKeyLast answer for an arguments scope", body = function( currentSpec ) {
				var res = firstLast( "one", "two", "three" );
				assertEquals( "a", res.first );
				assertEquals( "c", res.last );
				assertEquals( "a,b,c", res.keyList );
			});

			it( title = "a plain struct answers unordered", body = function( currentSpec ) {
				var res = plainView();
				assertEquals( false, res.isOrdered );
				assertEquals( "unordered", res.metaOrdered );
				assertEquals( 3, res.count );
			});

			// The rest of this file cannot reach this shape: every other fixture declares parameters, so its
			// arguments scope is populated before the closure binds it and takes the wrap branch. An empty
			// scope takes the other one, and that is where the order goes missing.
			it( title = "an empty arguments scope keeps order when a closure binds it", body = function( currentSpec ) {
				var res = emptyBound();
				assertEquals( 0, res.beforeCount );
				assertEquals( [ "zzz", "aaa" ], res.afterPuts );
				assertEquals( "zzz", res.first );
				assertEquals( "aaa", res.last );
			});

			// The verdict must track the map, not the constructor's flag: an ordered scope that lost its
			// order and still answers true is worse than one that answers false, because nothing can detect it.
			it( title = "an empty arguments scope reports the order it actually keeps", body = function( currentSpec ) {
				var res = emptyBound();
				assertEquals( res.isOrdered, res.afterPuts[ 1 ] == "zzz", "isOrdered must match the observed order, keys came back as [#arrayToList( res.afterPuts )#]" );
			});

		});

		describe( title = "Positional access on arguments", body = function() {

			it( title = "positional read works while the numeric key does not exist", body = function( currentSpec ) {
				var res = ordered( "one", "two", "three" );
				assertEquals( "one", res.at1 );
				assertEquals( "two", res.at2 );
				assertEquals( "three", res.at3 );
				assertEquals( false, res.exists1 );
			});

			it( title = "positional access shifts after structDelete of an earlier argument", body = function( currentSpec ) {
				var res = deleteOne( "one", "two", "three" );
				assertEquals( ["b", "c"], res.keyArray );
				assertEquals( "two", res.at1 );
				assertEquals( "three", res.at2 );
			});

			it( title = "a positional write adds a numeric key and leaves the parameter alone", body = function( currentSpec ) {
				var res = writePos( "one", "two", "three" );
				assertEquals( "one", res.viaName );
				assertEquals( "zac", res.viaPos );
				assertEquals( ["a", "b", "c", "1"], res.keyArray );
				assertEquals( 4, res.count );
			});

			it( title = "a string key write is the same operation as a positional write", body = function( currentSpec ) {
				var res = writeKey( "one", "two", "three" );
				assertEquals( "one", res.viaName );
				assertEquals( "zac", res.viaPos );
				assertEquals( "zac", res.viaStr );
				assertEquals( ["a", "b", "c", "1"], res.keyArray );
				assertEquals( 4, res.count );
			});

			it( title = "only a named write updates the parameter", body = function( currentSpec ) {
				var res = writeNamed( "one", "two", "three" );
				assertEquals( "zac", res.viaName );
				assertEquals( "zac", res.viaPos );
				assertEquals( ["a", "b", "c"], res.keyArray );
				assertEquals( 3, res.count );
			});

			it( title = "a deleted argument re-added lands at the tail", body = function( currentSpec ) {
				var res = reAddOne( "one", "two", "three" );
				assertEquals( ["b", "c", "A"], res.keyArray );
				assertEquals( ["b", "c", "A"], res.forIn );
			});

			it( title = "arguments.insert( 1, ... ) is the struct BIF and throws on a duplicate key", body = function( currentSpec ) {
				var res = insertAt( "one", "two", "three" );
				assertEquals( "key [1] already exist in struct", res.message );
				// the throw leaves the key view untouched
				assertEquals( ["a", "b", "c"], res.keyArray );
			});

		});

		describe( title = "Conversion and the java.util.Map surface", body = function() {

			it( title = "conversion materialises the numeric key and stops reporting order", body = function( currentSpec ) {
				var res = convertViaAppend( "one", "two", "three" );
				assertEquals( ["a", "b", "c", "1"], res.sourceKeys );
				assertEquals( ["a", "b", "c", "1"], res.targetKeys );
				assertEquals( true, res.sourceOrdered );
			});

			it( title = "duplicate copies the arguments scope without materialising a numeric key", body = function( currentSpec ) {
				var res = convertViaDuplicate( "one", "two", "three" );
				assertEquals( ["a", "b", "c"], res.originalKeys );
				assertEquals( ["a", "b", "c"], res.copyKeys );
			});

			it( title = "duplicate carries a numeric key a positional write created", body = function( currentSpec ) {
				var res = convertDuplicateAfterWrite( "one", "two", "three" );
				assertEquals( ["a", "b", "c", "1"], res.originalKeys );
				assertEquals( ["a", "b", "c", "1"], res.copyKeys );
			});
			it( title = "size and keySet match what CFML sees", body = function( currentSpec ) {
				var res = mapView( "one", "two", "three" );
				assertEquals( 3, res.javaSize );
				assertEquals( 3, res.cfSize );
				assertEquals( ["a", "b", "c"], res.javaKeys );
			});

			it( title = "the Map view shrinks after a delete", body = function( currentSpec ) {
				var res = mapViewDelete( "one", "two", "three" );
				assertEquals( 2, res.javaSize );
				assertEquals( 2, res.cfSize );
				assertEquals( ["b", "c"], res.javaKeys );
			});

		});

	}

	// ---- fixtures: the scope under test is a real UDF arguments scope, not a TestBox closure's ----

	private struct function ordered( a, b, c ) {
		var forIn = [];
		for ( var key in arguments ) arrayAppend( forIn, key );
		return {
			keyList: structKeyList( arguments ),
			keyArray: structKeyArray( arguments ),
			forIn: forIn,
			count: structCount( arguments ),
			isOrdered: structIsOrdered( arguments ),
			hasOrderedKey: structKeyExists( getMetadata( arguments ), "ordered" ),
			hasTypeKey: structKeyExists( getMetadata( arguments ), "type" ),
			at1: arguments[ 1 ],
			at2: arguments[ 2 ],
			at3: arguments[ 3 ],
			exists1: structKeyExists( arguments, 1 )
		};
	}
	// A zero-argument function so the closure captures an EMPTY arguments scope. The closure stashes that
	// same scope into the parent's variables — `local` would not work, a closure gets its own.
	private struct function emptyBound() {
		var closure = () => {
			variables.captured = arguments;
		};
		var beforeCount = structCount( arguments );
		closure();

		var bound = variables.captured;
		structInsert( bound, "zzz", 1 );
		structInsert( bound, "aaa", 2 );

		var first = "";
		var last = "";
		try {
			first = structKeyFirst( bound );
			last = structKeyLast( bound );
		}
		catch ( any e ) {
			first = e.message;
			last = e.message;
		}

		return {
			beforeCount: beforeCount,
			afterPuts: structKeyArray( bound ),
			isOrdered: structIsOrdered( bound ),
			first: first,
			last: last
		};
	}
	private struct function plainView() {
		var s = {};
		s.a = 1;
		s.b = 2;
		s.c = 3;
		return {
			isOrdered: structIsOrdered( s ),
			metaOrdered: getMetadata( s ).ordered,
			count: structCount( s )
		};
	}

	private struct function firstLast( a, b, c ) {
		var first = "";
		var last = "";
		try {
			first = structKeyFirst( arguments );
			last = structKeyLast( arguments );
		}
		catch ( any e ) {
			first = e.message;
			last = e.message;
		}
		return {
			first: first,
			last: last,
			keyList: structKeyList( arguments )
		};
	}

	private struct function deleteOne( a, b, c ) {
		structDelete( arguments, "a" );
		return {
			keyArray: structKeyArray( arguments ),
			at1: arguments[ 1 ],
			at2: arguments[ 2 ]
		};
	}

	private struct function reAddOne( a, b, c ) {
		structDelete( arguments, "a" );
		arguments.a = "one";
		var forIn = [];
		for ( var key in arguments ) arrayAppend( forIn, key );
		return {
			keyArray: structKeyArray( arguments ),
			keyList: structKeyList( arguments ),
			forIn: forIn
		};
	}

	private struct function writePos( a, b, c ) {
		arguments[ 1 ] = "zac";
		return {
			viaName: arguments.a,
			viaPos: arguments[ 1 ],
			keyArray: structKeyArray( arguments ),
			count: structCount( arguments )
		};
	}

	private struct function writeKey( a, b, c ) {
		arguments[ "1" ] = "zac";
		return {
			viaName: arguments.a,
			viaPos: arguments[ 1 ],
			viaStr: arguments[ "1" ],
			keyArray: structKeyArray( arguments ),
			count: structCount( arguments )
		};
	}

	private struct function writeNamed( a, b, c ) {
		arguments.a = "zac";
		return {
			viaName: arguments.a,
			viaPos: arguments[ 1 ],
			keyArray: structKeyArray( arguments ),
			count: structCount( arguments )
		};
	}

	private struct function insertAt( a, b, c ) {
		var message = "";
		try {
			arguments.insert( 1, "boom" );
		}
		catch ( any e ) {
			message = e.message;
		}
		return {
			message: message,
			keyArray: structKeyArray( arguments )
		};
	}

	private struct function convertViaAppend( a, b, c ) {
		arguments[ 1 ] = "zac";
		var target = structNew( "ordered" );
		structAppend( target, arguments, true );
		return {
			sourceKeys: structKeyArray( arguments ),
			targetKeys: structKeyArray( target ),
			sourceOrdered: structIsOrdered( arguments )
		};
	}

	private struct function convertViaDuplicate( a, b, c ) {
		return {
			originalKeys: structKeyArray( arguments ),
			copyKeys: structKeyArray( duplicate( arguments ) )
		};
	}

	private struct function convertDuplicateAfterWrite( a, b, c ) {
		arguments[ 1 ] = "zac";
		return {
			originalKeys: structKeyArray( arguments ),
			copyKeys: structKeyArray( duplicate( arguments ) )
		};
	}

	private struct function mapView( a, b, c ) {
		var map = createObject( "java", "java.util.HashMap" );
		map.putAll( arguments );
		var keys = [];
		var each = map.keySet().iterator();
		while ( each.hasNext() ) arrayAppend( keys, each.next() );
		return {
			javaSize: map.size(),
			cfSize: structCount( arguments ),
			javaKeys: keys
		};
	}

	private struct function mapViewDelete( a, b, c ) {
		structDelete( arguments, "a" );
		var map = createObject( "java", "java.util.HashMap" );
		map.putAll( arguments );
		var keys = [];
		var each = map.keySet().iterator();
		while ( each.hasNext() ) arrayAppend( keys, each.next() );
		return {
			javaSize: map.size(),
			cfSize: structCount( arguments ),
			javaKeys: keys
		};
	}
}
