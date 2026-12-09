component extends="org.lucee.cfml.test.LuceeTestCase" {

	/*
	 * argumentCollection + rest parameter bedrock.
	 *
	 * Pins flattenArgumentRest and resolveRest across every call shape:
	 * direct positional, array collection, named collection, forwarded
	 * arguments scope (pristine, after delete, rest-only callee), and
	 * the no-stray-int-key invariant.
	 *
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

		});

	}

}