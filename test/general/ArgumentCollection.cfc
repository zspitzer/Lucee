component extends="org.lucee.cfml.test.LuceeTestCase" {

	/*
	 * argumentCollection semantics matrix.
	 *
	 * Pins the current Lucee semantics of the argumentCollection merge + defineArguments fill
	 * as an invariance guard for the zero-copy resolver rewrite. Cross-engine ground truth was
	 * captured 2026-08-12 against ACF 2025 (2025,0,12,331922) and Lucee 8.0.0.172-SNAPSHOT;
	 * every case comments where ACF agrees or diverges.
	 *
	 * Observables, in order of cross-engine stability:
	 *  - declared slot values ( arguments.name )  — agree on both engines
	 *  - positional reads ( arguments[ n ] )      — agree on both engines, including leftover order,
	 *    EXCEPT when a stranded int key shadows a slot ( case 05 ): Lucee resolves arguments[ n ]
	 *    key-first ( ArgumentImpl.get retries numeric keys as int only on a key MISS ), ACF reads
	 *    purely by position
	 *  - full key order ( structKeyList )         — Lucee-ONLY pin. Lucee appends leftovers after the
	 *    declared slots; ACF interleaves the forwarded scope's keys with the declared ones
	 *    (e.g. case 01: ACF keys=[A,P1,B,P2,C,D,E] vs Lucee a,b,c,d,e,p1,p2). Key order is
	 *    therefore NOT a compat observable — it is pinned here purely as Lucee invariance.
	 *
	 * Known cross-engine gaps (each also commented on its case):
	 *  - scalar collection: Lucee re-inserts the literal under key [argumentCollection], ACF drops it
	 *  - nested magic key inside a collection: Lucee keeps it as a literal leftover key, ACF
	 *    recursively expands it into the declared slots
	 *  - declared param NAMED argumentCollection with default=arguments (LDEV-4287 shape): both
	 *    engines agree the magic key does NOT expand when it arrives via a declared-param default
	 *  - full null support: unpassed optional args are absent on Lucee but present-as-null on ACF
	 *    for every call shape (LDEV-6188 — regression; skipped target expectations live in
	 *    test/tickets/LDEV6188.cfc)
	 *  - aliasing: ARRAYS inside the collection arrive by reference on Lucee but are copied on
	 *    ACF ( structs alias on both engines; container-level mutations reach neither )
	 */

	function afterAll() {
		application action="update" nullSupport=false;
	}

	function run( testResults, testBox ) {

		describe( title="argumentCollection routing into declared slots", body=function() {

			// ACF 2025 agrees: c=V3 d=V4, byPos=[<null>,<null>,V3,V4,<null>,V1,V2]
			it( title="01 pristine forward — int keys route to their own slots, caller names strand as leftovers", body=function() {
				var args = fwdPristine( "V1", "V2", "V3", "V4" );
				expect( isNull( args.a ) ).toBeTrue();
				expect( isNull( args.b ) ).toBeTrue();
				expect( args.c ).toBe( "V3" );
				expect( args.d ).toBe( "V4" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,p1,p2" );
				expect( positionals( args ) ).toBe( "<null>,<null>,V3,V4,<null>,V1,V2" );
			});

			// ACF 2025 agrees: a positional key maps to the declared arg at its OWN integer, not at
			// its position within the iteration. Lucee <= 8.0.0.172 misrouted by iteration ordinal
			// here ( b=V3 c=V4 ); fixed to match ACF, ticket pending.
			// pre-fix: i counts source keys, so [2] lands on funcArgs[0] (slot a) instead of slot b
			it( title="02 forward after deleting the first named key — remaining int keys keep their own slots", body=function() {
				var args = fwdDeleteFirst( "V1", "V2", "V3", "V4" );
				expect( isNull( args.b ) ).toBeTrue();
				expect( args.c ).toBe( "V3" );
				expect( args.d ).toBe( "V4" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,p2" );
				expect( positionals( args ) ).toBe( "<null>,<null>,V3,V4,<null>,V2" );
			});

			// ACF 2025 agrees: d=V4 e=V5. Same misroute family as case 02 ( pre-fix Lucee: c=V4 d=V5 ).
			// pre-fix: same misroute — [3]/[4] land on funcArgs[1]/[2] instead of slots c/d
			it( title="03 forward after deleting a middle named key — int keys keep their own slots", body=function() {
				var args = fwdDeleteMiddle( "V1", "V2", "V3", "V4", "V5" );
				expect( isNull( args.c ) ).toBeTrue();
				expect( args.d ).toBe( "V4" );
				expect( args.e ).toBe( "V5" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,p1,p3" );
				expect( positionals( args ) ).toBe( "<null>,<null>,<null>,V4,V5,V1,V3" );
			});

			// ACF 2025 agrees: numeric-string keys in a plain struct literal route positionally too
			// ( on Lucee this happens via the defineArguments int-key probe, not the merge )
			it( title="04 plain struct with numeric-string keys — routes positionally", body=function() {
				var args = target( argumentCollection = { "3": "V3", "4": "V4" } );
				expect( args.c ).toBe( "V3" );
				expect( args.d ).toBe( "V4" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
			});

			// ACF 2025 agrees on the slots: c=NAMED d=V4, the colliding int key [3] strands as a
			// leftover key. Pre-fix Lucee: b=V3 c=NAMED d=V4, no strand.
			// pre-fix: [3] lands on funcArgs[1] (slot b), named c never collides, no strand
			// DIVERGENCE on the positional view of the strand: Lucee resolves arguments[ 3 ]
			// key-first, so the stranded key [3] SHADOWS slot 3 ( V3 twice, NAMED only reachable
			// by name ); ACF reads byPos purely positionally ( [<null>,<null>,NAMED,V4,<null>,V2,V3] ).
			it( title="05 named arg collides with an int key's slot — named wins, int key strands as leftover", body=function() {
				var args = fwdCollision( "V1", "V2", "V3", "V4" );
				expect( args.c ).toBe( "NAMED" );
				expect( args.d ).toBe( "V4" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,p2,3" );
				expect( positionals( args ) ).toBe( "<null>,<null>,V3,V4,<null>,V2,V3" );
			});

			// ACF 2025 agrees: a=NAMED — syntactic named args beat collection entries for the same key
			it( title="06 same key named at the call site AND in the collection — named wins", body=function() {
				var args = target( a = "NAMED", argumentCollection = { a: "COLL", b: "V2" } );
				expect( args.a ).toBe( "NAMED" );
				expect( args.b ).toBe( "V2" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
			});

			// check 3: an UNDECLARED named arg beats its argColl twin — case 06 is the declared-name collision,
			// this is the leftover collision: the named side wins and the dup entry tombstones, one x total
			it( title="06b undeclared named arg beats its collection twin — named wins, one leftover key", body=function() {
				var args = target( x = "NAMED", argumentCollection = { x: "COLL" } );
				expect( args.x ).toBe( "NAMED" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,x" );
			});

			// int-key parse traps: "0" must never index bridge[-1], "01" is not the canonical ArgumentIntKey
			// string for 1, and a 10-digit key must not overflow-wrap into a slot — all three strand as leftovers
			it( title="04b numeric-string traps — 0, 01 and a 10-digit key strand as leftovers, no slot routed", body=function() {
				var args = target( argumentCollection = { "0": "V0", "01": "V01", "1234567890": "BIG" } );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,01,1234567890,0" );
				expect( args[ "0" ] ).toBe( "V0" );
				expect( args[ "01" ] ).toBe( "V01" );
				expect( args[ "1234567890" ] ).toBe( "BIG" );
			});

			// Case 06 is the pour-side collision: a named key and an argColl key share the same name.
			// The named key wins because `values` already holds it when the pour hits `containsKey`.
			// Cases 06a-06d pin the birth-side: what happens when the call site itself carries
			// duplicate literal names, before any argColl is involved. The dup merge is `toFunctionValues`
			//'s `setEL` loop -- last-write-wins through the holder's scan. T3's distinctness tag
			// reads at this site: 06a/06b are the dup shapes the tag must withhold from, 06c/06d
			// are the shapes it must not false-positive on.

			// Two literal `a` names at the call site. The parser appends both entries, the emitter
			// writes both, so the array is [FV(a,1), FV(a,2), FV(b,3)]. `setEL` merges last-write-
			// wins: a=2. A blind `commit()` would publish both and flip to first-wins -- that is the
			// proof the tag needs.
			it( title="06a duplicate literal names at the call site -- last-write-wins", body=function() {
				var args = target( a = 1, a = 2, b = 3 );
				expect( args.a ).toBe( 2 );
				expect( args.b ).toBe( 3 );
			});

			// Same shape through a CFC method -- the Objects branch. The dup arrives via
			// `callWithNamedValues` on `ComponentImpl`, not the bare UDF path. Same merge,
			// different dispatch route.
			it( title="06b duplicate literal names via CFC method -- last-write-wins", body=function() {
				var c = new argcoll.Callee();
				var args = c.method( a = 1, a = 2, b = 3 );
				expect( args.a ).toBe( 2 );
				expect( args.b ).toBe( 3 );
			});

			// Dynamic name + literal name. `#x#=` resolves the name to the variable's string
			// (`x`), not its value -- so the keys are `x` and `a`, different keys entirely, no
			// collision. The tag's walk sees a non-`LitString` name and withholds (conservative),
			// but the merge path is a no-op here -- there is nothing to merge.
			it( title="06c dynamic name + literal name -- different keys, no collision", body=function() {
				var x = "x";
				var args = target( "#x#" = 9, a = 2 );
				expect( args.a ).toBe( 2 );
				expect( args.x ).toBe( 9 );
			});

			// Control: distinct literal names, no dup. The tag fires, blind fill is safe.
			it( title="06d control -- distinct literal names", body=function() {
				var args = target( a = 1, b = 3 );
				expect( args.a ).toBe( 1 );
				expect( args.b ).toBe( 3 );
			});

			// ACF 2025 agrees: b=V2 c=V3, p1 leftover
			it( title="07 forwarded scope holding an int-key tail — tail routes positionally", body=function() {
				var args = fwdTail( "V1", "V2", "V3" );
				expect( args.b ).toBe( "V2" );
				expect( args.c ).toBe( "V3" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,p1" );
				expect( positionals( args ) ).toBe( "<null>,V2,V3,<null>,<null>,V1" );
			});

			// ACF 2025 agrees: [9] lands as leftover under its own key [9], readable positionally
			it( title="08 int key beyond the declared count — becomes a leftover under its own key", body=function() {
				var args = target( argumentCollection = { "9": "V9", b: "V2" } );
				expect( args.b ).toBe( "V2" );
				expect( args[ "9" ] ).toBe( "V9" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,9" );
				expect( positionals( args ) ).toBe( "<null>,V2,<null>,<null>,<null>,V9" );
			});

			// ACF 2025 agrees on the POSITIONAL order ( byPos=[...,VP,VX,VY,VZ] ) — that is the
			// compat observable. ACF's key LIST interleaves ( [A,P1,B,C,D,E,X,Y,Z] ); the key-order
			// pin below is Lucee invariance only.
			it( title="09 forwarded scope of non-declared names — leftover order is preserved", body=function() {
				var args = fwdLeftovers( "VP", "VX", "VY", "VZ" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,p1,x,y,z" );
				expect( positionals( args ) ).toBe( "<null>,<null>,<null>,<null>,<null>,VP,VX,VY,VZ" );
			});

			// DIVERGENCE: ACF 2025 silently DROPS a scalar collection ( keys=[A,B,C,D,E] );
			// Lucee re-inserts the literal as a leftover under key [argumentCollection].
			// Pinned as current Lucee behaviour — do not silently "fix" this in the resolver.
			it( title="10 scalar collection — Lucee re-inserts the literal as a leftover (ACF drops it)", body=function() {
				var args = target( argumentCollection = "SCALAR" );
				expect( args ).toHaveKey( "argumentCollection" );
				expect( args[ "argumentCollection" ] ).toBe( "SCALAR" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,argumentCollection" );
			});

			// ACF 2025 agrees: array elements map positionally
			it( title="11 array collection — elements map positionally", body=function() {
				var args = target( argumentCollection = [ "V1", "V2", "V3" ] );
				expect( args.a ).toBe( "V1" );
				expect( args.b ).toBe( "V2" );
				expect( args.c ).toBe( "V3" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
			});

			// DIVERGENCE: ACF 2025 recursively EXPANDS a nested argumentCollection key
			// ( a=V1 b=V2, no literal key ); Lucee keeps it as a literal leftover and slot b
			// stays unfilled. Pinned as current Lucee behaviour.
			it( title="12 collection containing an argumentCollection key — Lucee keeps it literal (ACF expands)", body=function() {
				var args = target( argumentCollection = { a: "V1", argumentCollection: { b: "V2" } } );
				expect( args.a ).toBe( "V1" );
				expect( isNull( args.b ) ).toBeTrue();
				expect( args ).toHaveKey( "argumentCollection" );
				expect( args[ "argumentCollection" ].b ).toBe( "V2" );
			});

			// ACF 2025 agrees: degenerate control, all declared slots null
			it( title="13 empty struct collection — all declared slots stay null", body=function() {
				var args = target( argumentCollection = {} );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
				expect( positionals( args ) ).toBe( "<null>,<null>,<null>,<null>,<null>" );
			});

			// ACF 2025 agrees: a=V1 b=NB c=V3 — the mixed-shape happy path
			it( title="14 named arg plus collection filling different slots", body=function() {
				var args = target( b = "NB", argumentCollection = { a: "V1", c: "V3" } );
				expect( args.a ).toBe( "V1" );
				expect( args.b ).toBe( "NB" );
				expect( args.c ).toBe( "V3" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
			});

			// LDEV-4287 shape. ACF 2025 behaves IDENTICALLY: the magic key does NOT expand when it
			// arrives via a declared-param default — arguments holds the literal key only. The
			// ticket's requested expansion would diverge from ACF.
			// Note the default expression evaluates in the CALLEE's context, so `arguments` binds
			// the closure's own in-construction scope ( a self-reference ) — the outer caller's
			// a/b are unreachable through it on both engines.
			it( title="15 declared param named argumentCollection, default=arguments — no expansion (matches ACF)", body=function() {
				var args = declaredParamDefault( "V1", "V2" );
				expect( args ).notToHaveKey( "a" );
				expect( args ).toHaveKey( "argumentCollection" );
				expect( structKeyList( args ) ).toBe( "argumentCollection" );
				// the self-reference: the nested value is the same scope, not the caller's
				expect( structKeyList( args[ "argumentCollection" ] ) ).toBe( "argumentCollection" );
			});

			// ACF 2025 agrees: c=V3STR, no leftover. A caller writing arguments[ 3 ] past its
			// scope size stores the plain STRING key "3" ( ArgumentImpl.setEL(int) falls back to
			// a string key — not an int key ), and the fill's int-key probe still matches it by
			// hash equality, filling slot 3.
			it( title="16 string-numeric key from a past-size positional write — fills its slot", body=function() {
				var args = fwdStrNumKey();
				expect( args.c ).toBe( "V3STR" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
			});

			// DIVERGENCE: ACF 2025 gives the slot to the positional string key ( c=V3STR ) and
			// silently LOSES the named value — no leftover at all. Lucee lets named win and
			// strands the string key, same shadowing observable as case 05 ( the surviving key
			// "3" hides the positional read of slot 3 ). Pinned as current Lucee behaviour.
			it( title="17 string-numeric key loses its slot to a named key — drains as leftover", body=function() {
				var args = fwdStrNumCollision();
				expect( args.c ).toBe( "NAMED" );
				expect( args[ "3" ] ).toBe( "V3STR" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,3" );
				expect( positionals( args ) ).toBe( "<null>,<null>,V3STR,<null>,<null>,V3STR" );
			});

		});

		describe( title="other collection kinds", body=function() {

			// java.util.Map goes through its own merge branch ( keys copied verbatim, numeric-string
			// keys then route via the defineArguments int-key probe ). Lucee invariance pin — not
			// ACF-captured ( createObject java ).
			it( title="java.util.LinkedHashMap collection — named and numeric-string keys route like a struct", body=function() {
				var m = createObject( "java", "java.util.LinkedHashMap" ).init();
				m.put( "a", "V1" );
				m.put( "2", "V2" );
				m.put( "x", "VX" );
				var args = target( argumentCollection = m );
				expect( args.a ).toBe( "V1" );
				expect( args.b ).toBe( "V2" );
				expect( args.x ).toBe( "VX" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,x" );
			});

			// ordered struct literal — same Collection branch as a plain struct on Lucee
			// ( plain literals are already insertion-ordered here; on ACF they are not, which is
			// why the order-sensitive cases above forward an arguments scope instead )
			it( title="ordered struct literal collection", body=function() {
				var args = target( argumentCollection = [ b: "V2", a: "V1" ] );
				expect( args.a ).toBe( "V1" );
				expect( args.b ).toBe( "V2" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e" );
			});

		});

		describe( title="callee variety — same merge, different dispatch routes", body=function() {

			// CFC method via callWithNamedValues — same routing as a script UDF
			it( title="CFC method — int keys and names route identically to a UDF", body=function() {
				var c = new argcoll.Callee();
				var args = c.method( argumentCollection = { "2": "V2", x: "VX" } );
				expect( args.b ).toBe( "V2" );
				expect( args.x ).toBe( "VX" );
				expect( structKeyList( args ) ).toBe( "a,b,c,d,e,x" );
			});

			// The same mid-fill read that breaks a script UDF: an implicit component method whose
			// default reads an earlier declared argument. Same fill, different dispatch route.
			it( title="CFC method — default reads an earlier declared arg, positional", body=function() {
				var c = new argcoll.Callee();
				expect( c.earlier( "V1" ) ).toBe( "V1" );
			});

			it( title="CFC method — default reads through the scope, positional", body=function() {
				var c = new argcoll.Callee();
				expect( c.scopeEarlier( "V1" ) ).toBe( "V1" );
			});

			// control: every slot passed, so the default never runs on either jar
			it( title="CFC method — default not reached when the slot is passed", body=function() {
				var c = new argcoll.Callee();
				expect( c.earlier( "V1", "V2" ) ).toBe( "V2" );
			});

			// generated property accessors run defineArguments with the UDFAddProperty funcArgs —
			// the int-key branch is load-bearing here ( 2-arg setter forms ). Lucee invariance pin.
			it( title="generated setter — argumentCollection routes by name and by int key", body=function() {
				var c = new argcoll.Callee();
				c.setPropA( argumentCollection = { propA: "BYNAME" } );
				expect( c.getPropA() ).toBe( "BYNAME" );
				c.setPropA( argumentCollection = { "1": "BYPOS" } );
				expect( c.getPropA() ).toBe( "BYPOS" );
			});

			// onMissingMethod receives the collection EXPANDED ( extension-axis merge with no
			// declared args: names and int keys land verbatim, nothing routes ). Lucee invariance pin.
			it( title="onMissingMethod — collection is expanded into missingMethodArguments", body=function() {
				var c = new argcoll.Callee();
				var args = c.nope( argumentCollection = { a: "V1", "2": "V2" } );
				expect( args ).toHaveKey( "a" );
				expect( args.a ).toBe( "V1" );
				expect( args[ "2" ] ).toBe( "V2" );
				expect( args ).notToHaveKey( "argumentCollection" );
			});

			// cachedWithin functions run defineArguments through _callCachedWithin — the collection
			// must participate in the cache key exactly like named args. Lucee invariance pin.
			it( title="cachedWithin function — collection values drive the cache key", body=function() {
				var c = new argcoll.Callee();
				var r1 = c.cached( argumentCollection = { a: "V1" } );
				expect( r1.a ).toBe( "V1" );
				var r2 = c.cached( argumentCollection = { a: "V1" } );
				expect( r2.calls ).toBe( r1.calls ); // same args — served from cache
				var r3 = c.cached( argumentCollection = { a: "V2" } );
				expect( r3.a ).toBe( "V2" );
				expect( r3.calls ).toBe( r1.calls + 1 ); // different args — fresh call
			});

		});

		describe( title="defaults, required and re-entrancy", body=function() {

			// getDefaultValue can evaluate arbitrary CFML — here the default expression itself
			// calls a UDF via argumentCollection, re-entering defineArguments mid-fill. This is
			// the re-entrancy hazard the zero-copy resolver's per-call staging must survive.
			it( title="expression default re-enters defineArguments mid-fill", body=function() {
				var args = defExpr( argumentCollection = {} );
				expect( args.a ).toBe( "def-DX" );
				expect( args.b ).toBe( "LIT" );
			});

			// exact exception wording is an observable — frameworks match on it
			it( title="required arg missing from the collection — exception text", body=function() {
				try {
					reqFn( argumentCollection = { b: "V2" } );
					fail( "should have thrown" );
				}
				catch ( any ex ) {
					expect( ex.message ).toInclude( "[a]" );
					expect( ex.message ).toInclude( "is required but was not passed in" );
				}
			});

			it( title="required arg satisfied by an int key in the collection", body=function() {
				var args = reqFn( argumentCollection = { "1": "V1" } );
				expect( args.a ).toBe( "V1" );
			});
			it( title="required arg satisfied by an int key in the collection", body=function() {
				var args = reqFn( argumentCollection = { "1": "V1" } );
				expect( args.a ).toBe( "V1" );
			});

			// The argumentCollection lane publishes slot by slot on every version, so a default
			// reading an earlier argument resolves. The five below pass on the pre-split and the
			// post-split jar - invariance pins, not regression cases. The nested fill at the end
			// is the one that regressed.
			it( title="collection default reads an earlier declared arg by name", body=function() {
				expect( acEarlier( argumentCollection = { a: "V1" } ) ).toBe( "V1" );
			});

			it( title="collection default reads an earlier declared arg through the scope", body=function() {
				expect( acScope( argumentCollection = { a: "V1" } ) ).toBe( "V1" );
			});

			it( title="collection default is overridden by a named arg at the call site", body=function() {
				expect( acMix( argumentCollection = { a: "V1" }, b: "NB" ) ).toBe( "V1|NB" );
			});

			it( title="closure default reads an earlier arg arriving via the collection", body=function() {
				var closure = function( a, b = a ) {
					return arguments.b;
				};
				expect( closure( argumentCollection = { a: "V1" } ) ).toBe( "V1" );
			});

			it( title="lambda default reads an earlier arg arriving via the collection", body=function() {
				var lambda = ( a, b = a ) => b;
				expect( lambda( argumentCollection = { a: "V1" } ) ).toBe( "V1" );
			});

			// One fill nested inside another: the outer default calls a UDF via argumentCollection
			// and that call reads the outer `a`. Needs the outer scope visible mid-fill.
			it( title="nested fill — a collection default that itself calls via argumentCollection", body=function() {
				expect( acReentrant( "V1" ) ).toBe( "V1" );
			});

			// ---- mid-fill visibility by callee kind ----
			// Each of these reads `arguments` while the fill is running and returns the pre-split
			// result on a fixed jar. They are regressions, not pre-existing behaviour - the same
			// CFML passed before the resolve/fill split, for every callee kind.

			it( title="plain callback — default reads an earlier arg, slot unpassed", body=function() {
				expect( gapCallback( "X" ) ).toBe( "el=X idx=X" );
			});

			it( title="nested closure — inner default reads an inner earlier arg", body=function() {
				expect( gapNestedOuter( "A", "unused" ) ).toBe( "outerA=A b=B c=B" );
			});

			it( title="closure passed as an argument — callee default reads its own earlier arg", body=function() {
				var cb = function( c, d = c ) {
					return "cb=c=" & arguments.c & " d=" & arguments.d;
				};
				expect( gapCaller( "A", cb ) ).toBe( "cb=c=C d=C" );
			});

			// ---- bedrock: shapes the mechanism cannot reach ----

			// the default reads the closure's captured LOCAL scope, not `arguments`
			it( title="closure default reads the defining scope's local, not arguments", body=function() {
				expect( gapDefiningLocal( "E" ) ).toBe( "x=P y=E" );
			});

			// every slot supplied, so the default never runs
			it( title="arrayEach callback — every slot supplied, the default never runs", body=function() {
				var seen = [];
				[ "A", "B" ].each( function( el, idx ) {
					seen.append( "el=" & el & " idx=" & idx );
				} );
				expect( seen.toList( "," ) ).toBe( "el=A idx=1,el=B idx=2" );
			});

			// forwarded scope with MATCHING parameter names - the collection really carries a/b
			it( title="forwarded scope, names match — both slots route", body=function() {
				expect( gapFwdSameNames( "A", "B" ) ).toBe( "B" );
			});

			it( title="forwarded scope, names match — defaulted slot unpassed still resolves", body=function() {
				expect( gapFwdOnePassed( "A" ) ).toBe( "A" );
			});

			// ---- pre-existing, broken on both jars, unrelated to the split ----

			// Empty collection: `a` was never passed and has no default, so reading it is a genuine
			// miss. Fails identically pre-split and post-split; skipped so it does not mask 2a.
			it( title="empty collection, default reads an unpassed arg — pre-existing miss", skip=true, body=function() {
				expect( function() {
					acEarlier( argumentCollection = {} );
				} ).toThrow();
			});

			// Reading `arguments.<declared-name>` mid-fill reports the message for the WRONG key: it
			// names `b` (the slot being filled) where a non-declared key correctly names itself.
			// Pre-existing on both jars - a misnamed exception, not a visibility failure.
			it( title="arguments.<declared-name> miss reports the enclosing slot's name — pre-existing", skip=true, body=function() {
				try {
					acScope( argumentCollection = {} );
					fail( "should have thrown" );
				}
				catch ( any ex ) {
					expect( ex.message ).toInclude( "B" );
				}
			});
		});

		describe( title="mutation and aliasing — what the callee shares with the source", body=function() {

			// ACF 2025 agrees: structs arrive BY REFERENCE — routed into a declared slot or not,
			// the callee mutates the caller's struct
			it( title="struct in a declared slot — callee mutation reaches the source (both engines)", body=function() {
				var src = { k: "ORIG" };
				mutStruct( argumentCollection = { s1: src } );
				expect( src.k ).toBe( "MUT" );
			});

			it( title="struct arriving as a leftover — callee mutation reaches the source (both engines)", body=function() {
				var src = { k: "ORIG" };
				mutLeftoverStruct( argumentCollection = { a: "V1", lo: src } );
				expect( src.k ).toBe( "MUT" );
			});

			// DIVERGENCE: arrays arrive BY REFERENCE on Lucee ( default passby ) — the callee's
			// append reaches the source. ACF 2025 copies arrays into arguments ( src stays len 1 ).
			it( title="array in a declared slot — shared by reference on Lucee (ACF copies)", body=function() {
				var src = [ "ORIG" ];
				mutArray( argumentCollection = { arr: src } );
				expect( arrayLen( src ) ).toBe( 2 );
			});

			it( title="array arriving as a leftover — shared by reference on Lucee (ACF copies)", body=function() {
				var src = [ "ORIG" ];
				mutLeftoverArray( argumentCollection = { a: "V1", loArr: src } );
				expect( arrayLen( src ) ).toBe( 2 );
			});

			// Lucee invariance pin: passby="value" ( cfargument tag syntax ) must still clone when
			// the arg arrives via the collection — castToAndClone firing on the argcoll path
			// ( no ACF equivalent; ACF has no passby attribute )
			it( title="passby=value arg (tag syntax) via collection — callee gets a clone", body=function() {
				var src = [ "ORIG" ];
				new argcoll.CalleeTag().mutArrayByValue( argumentCollection = { arr: src } );
				expect( arrayLen( src ) ).toBe( 1 );
			});

			// COMPILER GAP ( unticketed 2026-08-12 ): script-syntax passby="value" is silently
			// ignored — AbstrCFMLScriptTransformer hardcodes passByRef=true and stores inline arg
			// attributes as metadata only. Pinned as CURRENT behaviour ( by reference ); this row
			// flips when the parser gap is fixed.
			xit( title="passby=value arg (script syntax) — currently ignored, arrives by reference", body=function() {
				var src = [ "ORIG" ];
				mutArrayByValue( argumentCollection = { arr: src } );
				expect( arrayLen( src ) ).toBe( 2 );
			});

			// ACF 2025 agrees on container independence: rebinding a slot, inserting a fresh key
			// or deleting one inside the callee never reaches the source collection/scope —
			// the merge copies entries into a fresh container
			it( title="rebind + insert inside the callee — source collection unaffected (both engines)", body=function() {
				var coll = { a: "ORIG", b: "V2" };
				mutRebind( argumentCollection = coll );
				expect( coll.a ).toBe( "ORIG" );
				expect( coll ).notToHaveKey( "fresh" );
			});

			it( title="delete inside the callee — forwarded caller scope unaffected (both engines)", body=function() {
				var r = fwdDeleteInside( "V1", "LO" );
				expect( r ).toBeTrue();
			});

		});

		describe( title="argumentCollection under full null support (runtime toggle)", body=function() {

			beforeEach( function( currentSpec, data ) {
				application action="update" nullSupport=true;
			});

			afterEach( function( currentSpec, data ) {
				application action="update" nullSupport=false;
			});

			// LDEV-6188: ACF 2025 with nullSupport on has ALL declared keys present with unpassed
			// args as null, for every call shape. Lucee currently leaves them ABSENT. The rows
			// below pin CURRENT Lucee behaviour as invariance for the resolver rewrite — they are
			// expected to flip when the LDEV-6188 fix lands ( target expectations are the skipped
			// rows in test/tickets/LDEV6188.cfc ).

			xit( title="argumentCollection={} — unpassed optional args currently absent (LDEV-6188: ACF has them present-as-null)", body=function() {
				var args = target( argumentCollection = {} );
				expect( args ).notToHaveKey( "a" );
				expect( args ).notToHaveKey( "b" );
			});

			xit( title="partial collection — passed key present, unpassed currently absent (LDEV-6188: ACF present-as-null)", body=function() {
				var args = target( argumentCollection = { a: "V1" } );
				expect( args.a ).toBe( "V1" );
				expect( args ).notToHaveKey( "b" );
			});

			// both engines agree the default fills; the gap is only the unpassed no-default key
			// ( ACF: present-as-null; Lucee: absent )
			xit( title="declared default fills under full null support (both engines agree on the default)", body=function() {
				var args = withDefault( argumentCollection = {} );
				expect( args.a ).toBe( "D1" );
				expect( args ).notToHaveKey( "b" );
			});

		});

	}

	// ---- helpers: the standard callee plus the forwarding caller shapes ----

	// the standard callee: 5 untyped optional args, returns its own arguments scope
	private function target( a, b, c, d, e ) {
		return arguments;
	}

	private function withDefault( a = "D1", b ) {
		return arguments;
	}

	private function fwdPristine( p1, p2 ) {
		return target( argumentCollection = arguments );
	}

	private function fwdDeleteFirst( p1, p2 ) {
		structDelete( arguments, "p1" );
		return target( argumentCollection = arguments );
	}

	private function fwdDeleteMiddle( p1, p2, p3 ) {
		structDelete( arguments, "p2" );
		return target( argumentCollection = arguments );
	}

	private function fwdCollision( p1, p2 ) {
		structDelete( arguments, "p1" );
		return target( c = "NAMED", argumentCollection = arguments );
	}

	private function fwdTail( p1 ) {
		return target( argumentCollection = arguments );
	}

	private function fwdLeftovers( p1, x, y, z ) {
		return target( argumentCollection = arguments );
	}

	// past-size positional write: stores the plain string key "3", not an int key
	private function fwdStrNumKey() {
		arguments[ 3 ] = "V3STR";
		return target( argumentCollection = arguments );
	}

	private function fwdStrNumCollision() {
		arguments[ 3 ] = "V3STR";
		arguments.c = "NAMED";
		return target( argumentCollection = arguments );
	}

	private function mutStruct( s1, s2 ) {
		arguments.s1.k = "MUT";
	}

	private function mutLeftoverStruct( a ) {
		arguments.lo.k = "MUT";
	}

	private function mutArray( arr ) {
		arrayAppend( arguments.arr, "MUT" );
	}

	private function mutArrayByValue( any arr passby="value" ) {
		arrayAppend( arguments.arr, "MUT" );
	}

	private function mutLeftoverArray( a ) {
		arrayAppend( arguments.loArr, "MUT" );
	}

	private function mutRebind( a, b ) {
		arguments.a = "REBOUND";
		arguments.fresh = "NEW";
	}

	private function deleteInside( a ) {
		structDelete( arguments, "lo" );
	}

	private function fwdDeleteInside( a, lo ) {
		deleteInside( argumentCollection = arguments );
		return structKeyExists( arguments, "lo" );
	}

	private function defExpr( a = makeDefault(), b = "LIT" ) {
		return arguments;
	}

	private function makeDefault() {
		return inner( argumentCollection = { x: "DX" } );
	}

	private function inner( x ) {
		return "def-" & arguments.x;
	}

	private function reqFn( required a, b ) {
		return arguments;
	}

	// a default expression that reads an earlier argument. Present in the collection, the default
	// sees it on every version; the re-entrancy below is what the resolve/fill split broke.
	private function acEarlier( a, b = a ) {
		return arguments.b;
	}

	private function acScope( a, b = arguments.a ) {
		return arguments.b;
	}

	private function acMix( a, b = a ) {
		return arguments.a & "|" & arguments.b;
	}

	// the OUTER default calls a UDF via argumentCollection: one fill inside another. It reads
	// acEarlier's `a`, so it needs the outer scope published mid-fill - the case that regressed.
	private function acReentrant( a, b = acEarlier( argumentCollection = { a: a } ) ) {
		return arguments.b;
	}

	// ---- mid-fill visibility of `arguments` by callee kind ----
	// The resolve/fill split defers publication to commit(), so a default expression that reads an
	// earlier argument sees an empty scope. Every shape below reads `arguments` mid-fill and
	// worked before the split, so these are regressions, not pre-existing behaviour.
	private function gapCallback( el, idx = el ) {
		return "el=" & arguments.el & " idx=" & arguments.idx;
	}

	private function gapNestedOuter( a, unused ) {
		var inner = function( x, y = x ) {
			return "outerA=" & a & " b=" & arguments.x & " c=" & arguments.y;
		};
		return inner( "B" );
	}

	private function gapCaller( a, cb ) {
		return arguments.cb( "C" );
	}

	// bedrock: the default reads the closure's captured LOCAL scope, not `arguments`
	private function gapDefiningLocal( enclosing ) {
		var inner = function( x, y = enclosing ) {
			return "x=" & arguments.x & " y=" & arguments.y;
		};
		return inner( "P" );
	}

	// forwarded with MATCHING parameter names, so the caller's scope really carries a/b
	private function gapFwdSameNames( a, b ) {
		return acEarlier( argumentCollection = arguments );
	}

	private function gapFwdOnePassed( a ) {
		return acEarlier( argumentCollection = arguments );
	}
	// LDEV-4287 shape: closure DECLARES a parameter named argumentCollection, default = arguments
	private function declaredParamDefault( a, b ) {
		var inner = function( argumentCollection = arguments ) {
			return arguments;
		};
		return inner();
	}

	// positional reads across the whole scope, declared slots first then leftovers —
	// this is the cross-engine-stable view of leftover ORDER
	private function positionals( args ) {
		var out = [];
		var total = structCount( args );
		for ( var p = 1; p <= total; p++ ) {
			if ( isNull( args[ p ] ) ) arrayAppend( out, "<null>" );
			else arrayAppend( out, args[ p ] );
		}
		return arrayToList( out );
	}

	describe( title="tag-syntax arguments and the throw-mid-fill path", body=function() {

		// cfargument is the only syntax that carries required/castTo, so it is the only way to make
		// resolve() throw after some slots are already resolved. the read-back still applies: a
		// tag-declared default that reads an earlier argument is the same regression, and it is
		// broken even when every OTHER slot is passed - what matters is whether the reading slot
		// itself is passed, not the call shape
		it( title="tag-syntax default reads back to an earlier argument", body=function() {
			expect( new argcoll.CalleeTag().earlierTag() ).toBeStruct();
			expect( new argcoll.CalleeTag().earlierTag().b ).toBe( "AA" );
		});

		// the declaring slot is passed, so its own default never runs and there is nothing to read
		it( title="tag-syntax read-back is skipped when the reading slot is passed", body=function() {
			var r = new argcoll.CalleeTag().earlierTag( a = "ZZ", b = "YY" );
			expect( r.a ).toBe( "ZZ" );
			expect( r.b ).toBe( "YY" );
		});

		// required throws at slot 1, before slot 0's value could be read by anything downstream
		it( title="required throws before the fill completes", body=function() {
			expect( function() {
				new argcoll.CalleeTag().requiredAfterDefault( a = "AA" );
			} ).toThrow();
		});

		// a cast failure on a valid resolved slot: the throw happens mid-fill, and the caller must
		// still be usable afterwards - a burned scope leaking into the next call would show here
		it( title="cast failure mid-fill does not poison the next call", body=function() {
			var callee = new argcoll.CalleeTag();
			expect( function() {
				callee.castThrowsAfterDefault( a = "AA" );
			} ).toThrow();
			var r = callee.requiredAfterDefault( a = "QQ", b = "BB" );
			expect( r.a ).toBe( "QQ" );
			expect( r.b ).toBe( "BB" );
		});
		
	});

	describe( title="gap: born dup and bulk copy argColl shapes", body=function() {

		// genuine java Map argColl: born dup, named side still wins collisions
		it( title="07. LinkedHashMap argColl fills declared slots, named wins", body=function() {
			var target = function( a, b ) { return arguments; };
			var m = createObject( "java", "java.util.LinkedHashMap" ).init();
			m.put( "a", "C1" );
			m.put( "b", "C2" );
			var r = target( a="N1", argumentCollection=m );
			expect( r.a ).toBe( "N1" );
			expect( r.b ).toBe( "C2" );
		});

		// {2:"INT", "2":"STR"} collapses to one entry, first wins (flattenMap guard - probed on the values lane)
		it( title="08. Map int/string keys collapse, first wins", body=function() {
			var target = function( a="DEF" ) { return arguments; };
			var m = createObject( "java", "java.util.LinkedHashMap" ).init();
			m.put( 2, "INT" );
			m.put( "2", "STR" );
			m.put( "a", "V1" );
			var r = target( argumentCollection=m );
			expect( structCount( r ) ).toBe( 2 );
			expect( r[ 2 ] ).toBe( "INT" );
		});

		// null Map key converts to the "" key on the values lane, and on the born dup - pass [{a:"V1", null:"X"}] -> keys a,""
		it( title="09. Map null key lands as the empty-string key", body=function() {
			var target = function( a="DEF" ) { return arguments; };
			var m = createObject( "java", "java.util.LinkedHashMap" ).init();
			m.put( "a", "V1" );
			m.put( nullValue(), "X" );
			var r = target( argumentCollection=m );
			expect( r.a ).toBe( "V1" );
			expect( r[ "" ] ).toBe( "X" );
		});

		// java List argColl: int keys by position
		it( title="10. ArrayList argColl fills by position", body=function() {
			var target = function( a, b ) { return arguments; };
			var l = createObject( "java", "java.util.ArrayList" ).init();
			l.add( "L1" );
			l.add( "L2" );
			var r = target( argumentCollection=l );
			expect( r.a ).toBe( "L1" );
			expect( r.b ).toBe( "L2" );
		});

		// ArrayImpl argColl after a middle delete: positions stay contiguous from the caller's view
		it( title="11. array argColl after deleteAt fills by surviving position", body=function() {
			var target = function( a, b ) { return arguments; };
			var arr = [ "V1", "V2", "V3" ];
			arrayDeleteAt( arr, 2 );
			var r = target( argumentCollection=arr );
			expect( r.a ).toBe( "V1" );
			expect( r.b ).toBe( "V3" );
		});

		// empty argColls of every shape: param keeps its default
		it( title="12. empty Map/List/array argColls leave defaults alone", body=function() {
			var target = function( a="DEF" ) { return arguments; };
			expect( target( argumentCollection=[] ).a ).toBe( "DEF" );
			expect( target( argumentCollection=createObject( "java", "java.util.LinkedHashMap" ).init() ).a ).toBe( "DEF" );
			expect( target( argumentCollection=createObject( "java", "java.util.ArrayList" ).init() ).a ).toBe( "DEF" );
		});

	});

}
