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
}