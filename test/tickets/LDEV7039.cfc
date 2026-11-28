component extends="org.lucee.cfml.test.LuceeTestCase" labels="scopes" {

	function run( testResults, testBox ) {
		describe( "LDEV-7039 - a function's receiver position doesn't bind local / arguments", function() {

			it( title="structKeyExists(local, key) doesn't bind local", body=function( currentSpec ) {
				expect( receiverKeyExistsLocal() ).toBeFalse();
			});

			it( title="structCount(arguments) doesn't bind arguments", body=function( currentSpec ) {
				expect( receiverCountArguments() ).toBeFalse();
			});

			it( title="structKeyArray / structKeyList / structIsEmpty on a bare scope don't bind", body=function( currentSpec ) {
				var res = receiverKeyFunctions();
				expect( res.arguments ).toBeFalse();
				expect( res.local ).toBeFalse();
			});

			it( title="named arguments don't bind the receiver either", body=function( currentSpec ) {
				expect( receiverNamed() ).toBeFalse();
			});

			it( title="duplicate(local) doesn't bind local", body=function( currentSpec ) {
				expect( receiverDuplicate() ).toBeFalse();
			});

			it( title="the member form still doesn't bind", body=function( currentSpec ) {
				expect( memberForm() ).toBeFalse();
			});

			it( title="a bare scope in a value position still binds", body=function( currentSpec ) {
				expect( valuePositionLocal() ).toBeTrue();
				expect( valuePositionArguments( 1 ) ).toBeTrue();
			});

			it( title="passing a bare scope to a UDF still binds", body=function( currentSpec ) {
				expect( passedToUdf() ).toBeTrue();
			});

			it( title="assigning a bare scope still binds", body=function( currentSpec ) {
				expect( assignedToVariable() ).toBeTrue();
			});

			it( title="argumentCollection = arguments still binds", body=function( currentSpec ) {
				expect( argumentCollection() ).toBeTrue();
			});

			it( title="a function without a member name still binds", body=function( currentSpec ) {
				expect( notAMemberFunction() ).toBeTrue();
			});

			it( title="a read-only receiver leaves the local scope pooled", body=function( currentSpec ) {
				var first = receiverIdentity();
				var second = receiverIdentity();
				expect( second ).toBe( first );
			});

		});
	}

	// localScope() / argumentsScope() with no argument don't bind, so inspecting doesn't change the result.
	// The check has to be inline: inside a helper UDF, localScope() is the helper's own scope.

	private function receiverKeyExistsLocal() {
		local.rv = 1;
		if ( !structKeyExists( local, "rv" ) ) throw "local.rv is missing";
		return getPageContext().localScope().isBind();
	}

	private function receiverCountArguments() {
		structCount( arguments );
		return getPageContext().argumentsScope().isBind();
	}

	private function receiverKeyFunctions() {
		structKeyArray( arguments );
		structKeyList( local );
		structIsEmpty( local );
		return {
			"arguments": getPageContext().argumentsScope().isBind(),
			"local": getPageContext().localScope().isBind()
		};
	}

	private function receiverNamed() {
		local.rv = 1;
		if ( !structKeyExists( struct=local, key="rv" ) ) throw "local.rv is missing";
		return getPageContext().localScope().isBind();
	}

	private function receiverDuplicate() {
		local.rv = 1;
		var copy = duplicate( local );
		if ( copy.rv != 1 ) throw "duplicate lost local.rv";
		return getPageContext().localScope().isBind();
	}

	private function memberForm() {
		local.rv = 1;
		if ( !local.keyExists( "rv" ) ) throw "local.rv is missing";
		return getPageContext().localScope().isBind();
	}

	private function valuePositionLocal() {
		local.rv = 1;
		structInsert( application, "LDEV7039_local", local );
		structDelete( application, "LDEV7039_local" );
		return getPageContext().localScope().isBind();
	}

	private function valuePositionArguments( n ) {
		structInsert( application, "LDEV7039_arguments", arguments );
		structDelete( application, "LDEV7039_arguments" );
		return getPageContext().argumentsScope().isBind();
	}

	private function passedToUdf() {
		local.rv = 1;
		consume( local );
		return getPageContext().localScope().isBind();
	}

	private function assignedToVariable() {
		local.rv = 1;
		var ref = local;
		return getPageContext().localScope().isBind();
	}

	private function argumentCollection() {
		consumeCollection( argumentCollection=arguments );
		return getPageContext().argumentsScope().isBind();
	}

	private function notAMemberFunction() {
		local.rv = 1;
		if ( !isStruct( local ) ) throw "local is not a struct";
		return getPageContext().localScope().isBind();
	}

	private function receiverIdentity() {
		structKeyExists( local, "rv" );
		structCount( arguments );
		return createObject( "java", "java.lang.System" ).identityHashCode( getPageContext().localScope() );
	}

	private function consume( sct ) {
		sct.touched = true;
	}

	private function consumeCollection() {
		structCount( arguments );
	}

}
