component accessors="true" {

	property name="propA" type="string";

	variables.calls = 0;

	function method( a, b, c, d, e ) {
		return arguments;
	}

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		return arguments.missingMethodArguments;
	}

	function cached( a ) cachedWithin="request" {
		variables.calls++;
		return { a: arguments.a, calls: variables.calls };
	}

	// mid-fill visibility on an implicit component method: the default reads an earlier declared
	// argument. Broken by the resolve/fill split, which defers publication to commit().
	function earlier( a, b = a ) {
		return arguments.b;
	}

	function scopeEarlier( a, b = arguments.a ) {
		return arguments.b;
	}

}
