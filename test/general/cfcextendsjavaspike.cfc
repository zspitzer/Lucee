component extends="org.lucee.cfml.test.LuceeTestCase" {

	// spike probes for component extends="java:X" — measures, does not assume
	function testArrayListChild() {
		var arr = new cfcextendsjavaspike.ArrayListChild( spikeName="probe" );

		probe( "1 is-a ArrayList", () => {
			var isA = isInstanceOf( arr, "java.util.ArrayList" );
			echo( "isInstanceOf(arr, java.util.ArrayList) = " & isA & "\n" );
			expect( isA ).toBe( true );
		} );

		probe( "2 java method dispatch", () => {
			arr.add( "one" );
			arr.add( "two" );
			echo( "arr.len() = " & arr.len() & ", arr[1] = " & arr[1] & "\n" );
			expect( arr.len() ).toBe( 2 );
		} );

		probe( "3 CFML method dispatch", () => {
			echo( "arr.myMethod() = " & arr.myMethod() & "\n" );
			echo( "arr.cfmlOnly(21) = " & arr.cfmlOnly( 21 ) & "\n" );
			expect( arr.myMethod() ).toBe( "cfml-side:probe" );
		} );

		probe( "4 state on CFC side", () => {
			arr.spikeName = "mutated";
			expect( arr.spikeName ).toBe( "mutated" );
		} );

		probe( "5 getClass introspection", () => {
			echo( "arr.getClass().getName() = " & arr.getClass().getName() & "\n" );
			echo( "arr.getClass().getSuperclass().getName() = " & arr.getClass().getSuperclass().getName() & "\n" );
			echo( "isCustom(arr.myMethod) = " & isCustomFunction( arr.myMethod ) & "\n" );
		} );

		probe( "6 equals semantics", () => {
			var other = new cfcextendsjavaspike.ArrayListChild();
			other.add( "one" );
			other.add( "two" );
			echo( "arr.equals(other) = " & arr.equals( other ) & "\n" );
			echo( "arr == other = " & (arr == other) & "\n" );
		} );

		probe( "7 serialization", () => {
			echo( "serializeJSON(arr) = " & serializeJSON( arr ) & "\n" );
		} );

		probe( "8 toString", () => {
			echo( "arr.toString() = " & arr.toString() & "\n" );
		} );
	}

	private function probe( required string name, required function fn ) {
		try {
			arguments.fn();
			echo( "[PASS] " & name & "\n" );
		}
		catch ( any e ) {
			echo( "[ERROR] " & name & ": " & e.message & "\n" );
		}
	}

}