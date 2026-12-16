component extends="org.lucee.cfml.test.LuceeTestCase"	{

    private function checkArgs(a, b, c){
        expect( arguments.a ).toBe( "aa" );
        expect( arguments.1 ).toBe( "aa" );
        expect( arguments[ 1 ] ).toBe( "aa" );

        expect( arguments.b ).toBe( "bb" );
        expect( arguments.2 ).toBe( "bb" );
        expect( arguments[ 2 ] ).toBe( "bb" );

        expect( arguments.c ).toBe( "cc" );
        expect( arguments.3 ).toBe( "cc" );
        expect( arguments[ 3 ] ).toBe( "cc" );
    }

    public function testArgs() {
        checkArgs( "aa" , "bb" , "cc" );
    }

	// a positional call carries no callShape, so it must never be routed into the named lane -
	// plain scalars are not FunctionValueImpl and the named walk casts
	// values landing by name, by position and in declaration order is the proof it stayed positional
	public function testPositionalCallStaysPositional() {
		var target = function( a, b, c ) { return arguments; }
		var args = target( "V1", "V2", "V3" );
		expect( args.a ).toBe( "V1" );
		expect( args.b ).toBe( "V2" );
		expect( args.c ).toBe( "V3" );
		expect( args[ 1 ] ).toBe( "V1" );
		expect( args[ 2 ] ).toBe( "V2" );
		expect( args[ 3 ] ).toBe( "V3" );
		expect( structKeyList( args ) ).toBe( "a,b,c" );
	}

	// pin ii: a required arg passed explicit null counts as passed - the bridge's NOT_FOUND register is what
	// separates it from an unclaimed slot. observable identity with the values lane (member call, which still
	// routes through resolveValues) is the oracle, so the pin does not guess what the scope stores for a null
	public function testNamedRequiredExplicitNull() {
		var target = function( required a, b ) { return arguments; }
		var ns = getApplicationSettings().nullSupport;
		application action="update" nullSupport=true;
		try {
			var viaNamed = target( a=null, b="B" );
			var viaValues = new general.Arguments().requiredTarget( a=null, b="B" );
			expect( isNull( viaNamed.a ) ).toBe( isNull( viaValues.a ) );
			expect( structKeyExists( viaNamed, "a" ) ).toBe( structKeyExists( viaValues, "a" ) );
			expect( structKeyList( viaNamed ) ).toBe( structKeyList( viaValues ) );
			expect( viaNamed.b ).toBe( "B" );
		}
		finally {
			application action="update" nullSupport=ns;
		}
	}

	// member-call twin of the closure above: enters via toFunctionValues + resolveValues, the old lane
	private function requiredTarget( required a, b ) {
		return arguments;
	}

	// duplicate surplus keeps the first key position with the last value - values lane insertion order
	public function testNamedDuplicateSurplusOrder() {
		var target = function( a, b ) { return arguments; }
		var args = target( a="A", b="B", z=1, y=2, z=3 );
		expect( structKeyList( args ) ).toBe( "a,b,z,y" );
		expect( args.z ).toBe( 3 );
	}

	// dynamic numeric name: resolveValues probes name-then-int per slot, the melt's int fallback pass mirrors it
	public function testNamedNumericNameRoutesPositionally() {
		var target = function( a ) { return arguments; }
		var k = "1";
		var args = target( "#k#"="V1" );
		expect( args.a ).toBe( "V1" );
		expect( structKeyList( args ) ).toBe( "a" );
		// a real name for the slot beats the numeric key, which strands as a leftover
		var both = target( "#k#"="V1", a="N" );
		expect( both.a ).toBe( "N" );
		expect( structKeyList( both ) ).toBe( "a,1" );
		// duplicate numeric names keep the last value, like the values struct's overwrite
		var dupnum = target( "#k#"="A", "#k#"="B" );
		expect( dupnum.a ).toBe( "B" );
		expect( structKeyList( dupnum ) ).toBe( "a" );
	}

	// tripwire: dynamic numeric name + argColl currently stays off the melt lane (sniffed callShape gate),
	// so the argColl name wins the slot. If routing ever sends it into the melt, the int fallback runs before
	// walk 2's names pass and a would flip to V1 - update pin and fallback order together.
	public function testNumericNameWithAcStaysValuesShaped() {
		var target = function( a ) { return arguments; }
		var k = "1";
		var args = target( "#k#"="V1", argumentCollection={ a="C" } );
		expect( args.a ).toBe( "C" );
		expect( structKeyList( args ) ).toBe( "a,1" );
	}


	// two literal argumentCollection args: direct and member routes agree (first melts, second drains literal)
	public function testDoubleArgumentCollectionMatches() {
		var target = function( a, b ) { return arguments; }
		var direct = target( argumentCollection={ a="C1", b="C2" }, argumentCollection={ a="D1" } );
		var member = new general.Arguments().doubleAcTarget( argumentCollection={ a="C1", b="C2" }, argumentCollection={ a="D1" } );
		expect( structKeyList( direct ) ).toBe( structKeyList( member ) );
		expect( direct.a ).toBe( member.a );
		// literal shape, not just route equality: first argColl wins, second drains as a literal key
		// literal shape, not just route equality: first argColl wins, second drains as a literal key.
		// This is preserved values-lane behaviour (SAFE tagging ignores duplicate argColl names, blindFill
		// appends both, remove takes the first) - do not "fix" the tag without reading this pin.
		expect( structKeyList( direct ) ).toBe( "a,b,argumentCollection" );
		expect( direct.a ).toBe( "C1" );
		expect( direct.b ).toBe( "C2" );
	}

	// stage 7 pool: a default that itself births values (member call) while the outer rest callee's
	// pooled values struct is live mid-fill; the second call reuses the pool and stays correct
	public function testPooledValuesNestedDuringDefault() {
		var outer = function( a, b = new general.Arguments().nestedInner( argumentCollection={ x="IX" } ).x, ...rest ) { return arguments; }
		var r = outer( a="A" );
		expect( r.a ).toBe( "A" );
		expect( r.b ).toBe( "IX" );
		var r2 = outer( "A2" );
		expect( r2.a ).toBe( "A2" );
		expect( r2.b ).toBe( "IX" );
	}

	// the dup is a snapshot: a default mutating the source argColl mid-drain cannot change the outcome
	// (a read-through walk would miss the deleted z and pick up the inserted w at drain time)
	public function testArgCollSnapshotSurvivesDefaultMutation() {
		var coll = { a="A1", z="Z1" };
		var target = function( coll, a, b = new general.Arguments().mutateColl( coll ) ) { return arguments; }
		var args = target( coll=coll, argumentCollection = coll );
		expect( args.a ).toBe( "A1" );
		expect( args.b ).toBe( "BX" );
		expect( args.z ).toBe( "Z1" );
		expect( structKeyExists( args, "w" ) ).toBeFalse();

	}

	private function mutateColl( c ) {
		structDelete( c, "z" );
		structInsert( c, "w", "W1" );
		return "BX";
	}


	// rest slot explicit null: gathers under non-FNS, throws cast under FNS - both routes agree per mode
	public function testRestExplicitNullMatchesValuesLane() {
		var target = function( a, ...rest ) { return arguments; }
		var ns = getApplicationSettings().nullSupport;
		try {
			application action="update" nullSupport=false;
			var d1 = target( a="A", rest=nullValue() );
			var m1 = new general.Arguments().restTarget( a="A", rest=nullValue() );
			expect( serializeJSON( d1.rest ) ).toBe( serializeJSON( m1.rest ) );
			application action="update" nullSupport=true;
			var threwD = false;
			var threwM = false;
			var msgD = "";
			var msgM = "";
			try { target( a="A", rest=nullValue() ); } catch ( e ) { threwD = true; msgD = e.message; }
			try { new general.Arguments().restTarget( a="A", rest=nullValue() ); } catch ( e ) { threwM = true; msgM = e.message; }
			expect( threwD ).toBe( threwM );
			expect( threwD ).toBeTrue();
			// same cast failure both routes (function names differ by construction)
			expect( find( "Can't cast Null value to value of type [array]", msgD ) ).toBeGT( 0 );
			expect( find( "Can't cast Null value to value of type [array]", msgM ) ).toBeGT( 0 );
		}
		finally { application action="update" nullSupport=ns; }
	}

	private function restTarget( a, ...rest ) {
		return arguments;
	}


	private function nestedInner( x ) {
		return arguments;
	}


	private function doubleAcTarget( a, b ) {
		return arguments;
	}


	// pin iii: duplicate undeclared surplus under !SAFE (duplicate literal names, so the compiler withholds the
	// safe tag) publishes one key, last value - the walk's overwrite-and-dedupe, never a blind duplicate
	public function testNamedDuplicateSurplusDedupes() {
		var target = function( a, b ) { return arguments; }
		var args = target( a="A", b="B", z=1, z=2 );
		expect( structKeyList( args ) ).toBe( "a,b,z" );
		expect( args.z ).toBe( 2 );
	}

	// pin iv: a zero-declared UDF called by name - no template to deref, the surplus lands in the tail
	public function testNamedZeroDeclaredSurplus() {
		var target = function() { return arguments; }
		var args = target( x="X" );
		expect( structKeyList( args ) ).toBe( "x" );
		expect( args.x ).toBe( "X" );
	}

	// pin v: a cast failure on the second slot throws mid-fill with the first slot already published -
	// the discard must leave the pooled scope clean, so the next call on it sees no phantom slots
	public function testNamedCastFailureDiscardsFill() {
		var target = function( a, numeric b, c ) { return arguments; }
		expect( function() { target( a="A", b="notanumber", c="C" ); } ).toThrow();
		var args = target( a="A2", b=42, c="C2" );
		expect( structKeyList( args ) ).toBe( "a,b,c" );
		expect( args.a ).toBe( "A2" );
		expect( args.b ).toBe( 42 );
		expect( args.c ).toBe( "C2" );
	}

    public function testArgumentCollection() skip=true {
        _testClosureArgumentCollection( a=1, b=2 );
    }

    private function _testClosureArgumentCollection( a , b ){
        expect( arguments.a ).toBe( 1 );
        expect( arguments.b ).toBe( 2 );
        expect(function(argumentCollection=arguments){
            expect( arguments.a ).toBe( 1 );
            expect( arguments.b ).toBe( 2 );
        }).notToThrow();
    }
	// a default expression that reads an earlier declared argument: the fill must publish each
	// slot as it is written, so the expression sees the scope mid-fill rather than an empty one
	private function defaultReadsEarlier( a, b = a ) {
		return arguments.b;
	}

	private function defaultReadsScope( a, b = arguments.a ) {
		return arguments.b;
	}

	private function defaultLiteral( a, b = "LIT" ) {
		return arguments.b;
	}

	private function defaultAllPassed( a, b ) {
		return arguments.b;
	}

	public function testDefaultReadsEarlierPositional() {
		expect( defaultReadsEarlier( "aa" ) ).toBe( "aa" );
	}

	public function testDefaultReadsScopePositional() {
		expect( defaultReadsScope( "aa" ) ).toBe( "aa" );
	}

	public function testDefaultReadsEarlierClosurePositional() {
		var closure = function( a, b = a ) {
			return arguments.b;
		};
		expect( closure( "aa" ) ).toBe( "aa" );
	}

	public function testDefaultReadsEarlierLambdaPositional() {
		var lambda = ( a, b = a ) => b;
		expect( lambda( "aa" ) ).toBe( "aa" );
	}

	// control: with every declared slot passed the default never runs, so this passes on the
	// broken jar too - it pins that the failure above is the fill's visibility and not the call
	public function testDefaultAllSlotsPassed() {
		expect( defaultAllPassed( "aa", "bb" ) ).toBe( "bb" );
	}
	// control: a literal default reads nothing and passes on both jars
	public function testDefaultLiteral() {
		expect( defaultLiteral( "aa" ) ).toBe( "LIT" );
	}

	// reads back the value the CALLER supplied, not the declaration's default. an implementation
	// that snapshots defaults at declaration time instead of reading the filled slot returns "aa"
	// here and every literal-default test above still passes, so this is the one that catches it
	private function defaultReadsCallerValue( a = "aa", b = a ) {
		return arguments.b;
	}

	public function testDefaultReadsCallerValue() {
		expect( defaultReadsCallerValue( "XX" ) ).toBe( "XX" );
		expect( defaultReadsCallerValue() ).toBe( "aa" );
	}

	private function defaultChainTyped( boolean restful = true, boolean methods = arguments.restful, boolean mapFormat = true ) {
		return { restful: arguments.restful, methods: arguments.methods, mapFormat: arguments.mapFormat };
	}

	// positional type syntax ( `<type> <name> = <default>` ) parses as a type, not as an extra
	// argument - getMetaData reports 3 parameters with type=boolean, not 6 arguments. the call is
	// zero-argument, which is still the positional lane ( args != null, length 0 ) -> resolve()
	// -> broken on the split jar. the NAMED variant below is the lane that already works
	public function testDefaultReadsEarlierTyped() {
		var r = defaultChainTyped();
		expect( r.restful ).toBe( true );
		expect( r.methods ).toBe( true );
		expect( r.mapFormat ).toBe( true );
	}

	// invariance pin, NOT a regression: a NAMED call takes defineArguments(values) -> resolveValues,
	// which writes through set() and publishes slot by slot, so this passed before the split and
	// still passes. it guards the lane that already works, and it is the control that shows the
	// failure is the positional resolve() fill rather than typed declarations in general
	public function testDefaultReadsEarlierTypedOverridden() {
		var r = defaultChainTyped( restful = false, methods = true );
		expect( r.restful ).toBe( false );
		expect( r.methods ).toBe( true );
	}

	public function testDefaultReadsEarlierTypedFollowsCallerNamed() {
		var r = defaultChainTyped( restful = false );
		expect( r.restful ).toBe( false );
		expect( r.methods ).toBe( false );
	}

	// forward read: a default referencing a slot declared LATER. this must FAIL on every jar,
	// before and after the fix - publishing per slot restores reading BACK to resolved slots and
	// must not incidentally make slot i see slot i+1. written now so the fix has a guard waiting
	// rather than being trusted to publish exactly enough and no more
	private function defaultReadsLater( a = b, b = "BB" ) {
		return arguments.a;
	}

	private function defaultReadsLaterChainTyped( restful = methods, boolean methods = false ) {
		return arguments.restful;
	}

	public function testDefaultReadsLaterFails() {
		expect( function() { defaultReadsLater(); } ).toThrow();
	}

	public function testDefaultReadsLaterTypedFails() {
		expect( function() { defaultReadsLaterChainTyped(); } ).toThrow();
	}

	// control: the same function is fine when the later slot IS passed, because the default that
	// reads forward never runs - so the guard above is about evaluation order, not about refs
	public function testDefaultReadsLaterPassedIsFine() {
		expect( defaultReadsLater( "AA" ) ).toBe( "AA" );
	}

	// pin vi: surplus past one mask word - 70 undeclared named args exercise the heap mask words
	// (a single long would wrap at bit 64 and silently drop or alias the tail)
	public function testNamedSurplusPastMaskWord() {
		var target = function( a ) { return arguments; }
		var args = target( a="A", s1=1, s2=2, s3=3, s4=4, s5=5, s6=6, s7=7, s8=8, s9=9, s10=10, s11=11, s12=12, s13=13, s14=14, s15=15, s16=16, s17=17, s18=18, s19=19, s20=20, s21=21, s22=22, s23=23, s24=24, s25=25, s26=26, s27=27, s28=28, s29=29, s30=30, s31=31, s32=32, s33=33, s34=34, s35=35, s36=36, s37=37, s38=38, s39=39, s40=40, s41=41, s42=42, s43=43, s44=44, s45=45, s46=46, s47=47, s48=48, s49=49, s50=50, s51=51, s52=52, s53=53, s54=54, s55=55, s56=56, s57=57, s58=58, s59=59, s60=60, s61=61, s62=62, s63=63, s64=64, s65=65, s66=66, s67=67, s68=68, s69=69, s70=70 );
		expect( structCount( args ) ).toBe( 71 );
		expect( args.s64 ).toBe( 64 );
		expect( args.s65 ).toBe( 65 );
		expect( args.s70 ).toBe( 70 );
	}
}