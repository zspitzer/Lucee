component extends="org.lucee.cfml.test.LuceeTestCase" labels="serialize" {

	/**
	 * Serialise through a plain JDK stream rather than objectSave()/objectLoad(), so the wire text is available to
	 * assert on - the concrete map class recorded in the stream is the thing 7.x needs. The byte array has to be
	 * JavaCast to byte[] on the way back in, otherwise CFML hands the stream a String.
	 */
	function wireRoundTrip( obj ) {
		var bos = createObject( "java", "java.io.ByteArrayOutputStream" );
		var out = createObject( "java", "java.io.ObjectOutputStream" ).init( bos );
		out.writeObject( obj );
		out.close();
		var in = createObject( "java", "java.io.ObjectInputStream" ).init( createObject( "java", "java.io.ByteArrayInputStream" ).init( javaCast( "byte[]", bos.toByteArray() ) ) );
		var loaded = in.readObject();
		in.close();
		return [ loaded, bos.toString( "ISO-8859-1" ) ];
	}

	function run( testResults, testBox ) {
		describe( "LDEV-7005 StructImpl wire format", function() {

			it( title="StructImpl declares the 7.x persistent fields in the wire order", body=function( currentSpec ) {
				var fields = createObject( "java", "java.io.ObjectStreamClass" ).lookup( createObject( "java", "java.lang.Class" ).forName( "lucee.runtime.type.StructImpl" ) ).getFields();
				var names = [];
				for ( var i = 1; i <= arrayLen( fields ); i++ ) names.append( fields[ i ].getName() );
				// serialPersistentFields replaces automatic discovery, so `backend` must not appear at all, and the
				// two fields have to keep the order 7.x wrote them in - the wire format is positional.
				expect( names ).toBe( [ "type", "map" ] );
			});

			it( title="a struct round-trips through Java serialisation", body=function( currentSpec ) {
				var sct = { one=1, two="two", three=[ 3 ], four={ five=5 } };
				var pair = wireRoundTrip( sct );
				expect( pair[ 1 ] ).toBe( sct );
			});

			it( title="an ordered struct keeps its key order", body=function( currentSpec ) {
				var sct = structNew( "ordered" );
				structInsert( sct, "b", 2 );
				structInsert( sct, "a", 1 );
				structInsert( sct, "c", 3 );
				var pair = wireRoundTrip( sct );
				expect( structKeyList( pair[ 1 ] ) ).toBe( structKeyList( sct ) );
			});

			// structNew("casesensitive") wraps a JDK map in MapAsStruct, so CFML key normalisation happens before
			// the wrapper sees it - the same keys the source holds have to come back, whatever their case.
			it( title="a case-sensitive struct keeps its keys", body=function( currentSpec ) {
				var sct = structNew( "casesensitive" );
				sct.someKey = "value";
				sct.otherKey = "other";
				var pair = wireRoundTrip( sct );
				expect( structKeyList( pair[ 1 ] ) ).toBe( structKeyList( sct ) );
				expect( pair[ 1 ] ).toBe( sct );
			});

			// A null value is a HashMap entry like any other; it must not be dropped by the snapshot.
			it( title="a null value survives the round trip", body=function( currentSpec ) {
				var sct = structNew();
				sct.empty = "";
				sct.nil = javaCast( "null", "" );
				var pair = wireRoundTrip( sct );
				expect( structKeyList( pair[ 1 ] ) ).toBe( structKeyList( sct ) );
				expect( pair[ 1 ].get( "nil", "missing" ) ).toBe( sct.get( "nil", "missing" ) );
				expect( pair[ 1 ].empty ).toBe( "" );
			});

			it( title="a struct nested in an array round-trips", body=function( currentSpec ) {
				var arr = [ 1, "two", [ 3 ], { four=4 }, javaCast( "null", "" ), 6 ];
				expect( wireRoundTrip( arr )[ 1 ] ).toBe( arr );
			});

			// The holder is storage, never wire format: its class name on the stream is a ClassNotFoundException on an
			// older node, exactly like ConcurrentHashMapNullSupportJDK.
			it( title="a KV-backed struct carries no Lucee storage class on the wire", body=function( currentSpec ) {
				var sct = createObject( "java", "lucee.runtime.type.StructImpl" ).init( 4096, 32 );
				structInsert( sct, "b", 2 );
				structInsert( sct, "a", 1 );
				var pair = wireRoundTrip( sct );
				var wire = pair[ 2 ];
				expect( find( "KeyValueHolder", wire ) ).toBe( 0 );
				expect( find( "KVBackend", wire ) ).toBe( 0 );
				expect( find( "backend", wire ) ).toBe( 0 );
				expect( find( "java.util.LinkedHashMap", wire ) ).toBeGT( 0 );
				expect( structKeyList( pair[ 1 ] ) ).toBe( structKeyList( sct ) );
				expect( pair[ 1 ] ).toBe( sct );
			});
		});
	}
}
