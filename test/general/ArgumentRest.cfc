component extends="org.lucee.cfml.test.LuceeTestCase" {

	/*
	 * argumentCollection + rest parameter bedrock.
	 *
	 * Pins flattenArgumentRest and resolveRest across every call shape:
	 * direct positional, array collection, named collection, forwarded
	 * arguments scope (pristine, after delete, rest-only callee), sparse
	 * ordered-struct keys, and the no-stray-int-key invariant.
	 * LDEV6947.cfc stays as the ticket pin.
	 */

	function run( testResults, testBox ) {

		describe( title="rest parameter — argumentCollection into (...rest)", body=function() {

			it( title="1. direct positional — declared slots fill, surplus gathers into rest", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var args = restTarget( "V1", "V2", "V3", "V4" );
				expect( args.a ).toBe( "V1" );
				expect( args.b ).toBe( "V2" );
				expect( args.rest ).toBe( [ "V3", "V4" ] );
				expect( structKeyList( args ) ).toBe( "a,b,rest" );
			});

			it( title="2. direct positional with no surplus — rest is an empty array", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				expect( restTarget( "V1", "V2" ).rest ).toBe( [] );
			});

			it( title="3. named args fill every slot including rest — no collection involved", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var args = restTarget( a="V1", b="V2", rest=["R1", "R2"] );
				expect( args.a ).toBe( "V1" );
				expect( args.b ).toBe( "V2" );
				expect( args.rest ).toBe( [ "R1", "R2" ] );
			});

			it( title="4. array argumentCollection — surplus elements gather into rest", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				expect( restTarget( argumentCollection=[ "V1", "V2", "V3", "V4" ] ).rest ).toBe( [ "V3", "V4" ] );
			});

			// wrapper's named keys (p1, p2) don't match callee's (a, b) so they strand as leftovers
			it( title="5. forwarded scope — mismatched named keys strand, surplus int keys gather", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var fwd = function( p1, p2 ) {
					// pass [ p1="V1", p2="V2", 3="V3", 4="V4" ]
					return restTarget( argumentCollection = arguments );
				}
				var args = fwd( "V1", "V2", "V3", "V4" ); // returns {a:null, b:null, rest:["V3","V4"]}
				expect( isNull( args.a ) ).toBeTrue();
				expect( isNull( args.b ) ).toBeTrue();
				expect( args.rest ).toBe( [ "V3", "V4" ] );
				expect( structKeyList( args ) ).toBe( "a,b,rest,p1,p2" );
			});

			it( title="6. forwarded after deleting the first named key — survivor strands, surplus gathers", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var fwdDeleteFirst = function( p1, p2 ) {
					structDelete( arguments, "p1" );
					// pass [ p2="V2", 3="V3", 4="V4" ]
					return restTarget( argumentCollection = arguments );
				}
				var args = fwdDeleteFirst( "V1", "V2", "V3", "V4" ); // returns {a:null, p2:"V2", rest:["V3","V4"]}
				expect( isNull( args.a ) ).toBeTrue();
				expect( args.p2 ).toBe( "V2" );
				expect( args.rest ).toBe( [ "V3", "V4" ] );
				expect( structKeyList( args ) ).toBe( "a,b,rest,p2" );
			});

			it( title="7. forwarded after deleting a middle named key — named leftover survives, surplus gathers", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var fwdDeleteMiddle = function( p1, p2, p3 ) {
					structDelete( arguments, "p2" );
					// pass [ p1="V1", p3="V3", 4="V4", 5="V5" ]
					return restTarget( argumentCollection = arguments );
				}
				var args = fwdDeleteMiddle( "V1", "V2", "V3", "V4", "V5" ); // returns {a:null, b:null, p3:"V3", rest:["V4","V5"]}
				expect( isNull( args.a ) ).toBeTrue();
				expect( isNull( args.b ) ).toBeTrue();
				expect( args.p3 ).toBe( "V3" );
				expect( args.rest ).toBe( [ "V4", "V5" ] );
				expect( structKeyList( args ) ).toBe( "a,b,rest,p1,p3" );
			});

			it( title="8. forwarded with no surplus — rest is empty", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var fwd = function( p1, p2 ) {
					// pass [ p1="V1", p2="V2" ]
					return restTarget( argumentCollection = arguments );
				}
				var args = fwd( "V1", "V2" ); // returns {a:null, rest:[]}
				expect( isNull( args.a ) ).toBeTrue();
				expect( args.rest ).toBe( [] );
			});

			it( title="9. rest-only callee, direct positional — every arg is surplus", body=function() {
				var restOnly = function( ...rest ) { return arguments; }
				var args = restOnly( "V1", "V2", "V3" );
				expect( args.rest ).toBe( [ "V1", "V2", "V3" ] );
			});

			it( title="10. rest-only callee, forwarded — zero-param wrapper, all int keys gather", body=function() {
				var restOnly = function( ...rest ) { return arguments; }
				var fwd = function() {
					// pass [ 1="V1", 2="V2", 3="V3" ]
					return restOnly( argumentCollection = arguments );
				}
				var args = fwd( "V1", "V2", "V3" ); // returns {rest:["V1","V2","V3"]}
				expect( args.rest ).toBe( [ "V1", "V2", "V3" ] );
			});

			it( title="11. forwarded scope leaves no stray integer keys — surplus drained into rest", body=function() {
				var restTarget = function( a, b, ...rest ) { return arguments; }
				var fwd = function( p1, p2 ) {
					// pass [ p1="V1", p2="V2", 3="V3", 4="V4" ]
					return restTarget( argumentCollection = arguments );
				}
				var args = fwd( "V1", "V2", "V3", "V4" );
				var intKeys = structKeyArray( args ).filter( function( k ) {
					return isNumeric( k ) && k == int( k );
				} );
				expect( intKeys ).toBe( [] );
			});
			// A gap in the keys does not end rest — "5" is a surplus positional like any other, gathered by
			// its position, and no integer key may survive on arguments. The key is the position, so the
			// array order comes from the keys, never from the collection's iteration order.
			it( title="12. ordered struct argumentCollection — sparse int keys gather into rest, gaps close", body=function() {
				var restTarget = function( a, ...rest ) { return arguments; }
				var ac = structNew( "ordered" );
				ac.a = "A1";
				ac[ 2 ] = "S2";
				ac[ 3 ] = "S3";
				ac[ 5 ] = "S5";
				var args = restTarget( argumentCollection = ac );
				expect( args.a ).toBe( "A1" );
				expect( args.rest ).toBe( [ "S2", "S3", "S5" ] );
				expect( structKeyList( args ) ).toBe( "a,rest" );
			});

			// position, not insertion order: 2 is before 5 even though 5 was added first
			it( title="13. ordered struct argumentCollection — rest is ordered by numeric position, not insertion", body=function() {
				var restTarget = function( a, ...rest ) { return arguments; }
				var ac = structNew( "ordered" );
				ac[ 5 ] = "S5";
				ac[ 2 ] = "S2";
				ac.a = "A1";
				var args = restTarget( argumentCollection = ac );
				expect( args.rest ).toBe( [ "S2", "S5" ] );
			});

			// numeric value, not lexical string order: "2" sorts before "10"
			it( title="14. ordered struct argumentCollection — rest is ordered numerically (2 before 10)", body=function() {
				var restTarget = function( a, ...rest ) { return arguments; }
				var ac = structNew( "ordered" );
				ac[ 10 ] = "ten";
				ac[ 2 ] = "two";
				ac.a = "A1";
				var args = restTarget( argumentCollection = ac );
				expect( args.rest ).toBe( [ "two", "ten" ] );
			});

			// only canonical positive integers are positions: "0", leading-zero "01" and "1.5" are named leftovers
			it( title="15. non-positional numeric keys stay named leftovers alongside rest", body=function() {
				var restTarget = function( a, ...rest ) { return arguments; }
				var ac = structNew( "ordered" );
				ac.a = "A1";
				ac[ "0" ] = "zero";
				ac[ "01" ] = "ohone";
				ac[ "1.5" ] = "onefive";
				ac.x = "X";
				ac[ 2 ] = "S2";
				var args = restTarget( argumentCollection = ac );
				expect( args.rest ).toBe( [ "S2" ] );
				expect( structKeyList( args ) ).toBe( "a,rest,0,01,1.5,X" );
			});

			// a numeric key claiming the rest slot loses to the named spelling; the collection copy is dropped
			it( title="16. named int spelling beats an argColl key at the same rest position", body=function() {
				var restTarget = function( a, ...rest ) { return arguments; }
				var k = "2";
				var args = restTarget( "#k#"="N", argumentCollection={ 2="D" } );
				expect( args.rest ).toBe( [ "N" ] );
				expect( structKeyList( args ) ).toBe( "a,rest" );
			});



		});

	}

}