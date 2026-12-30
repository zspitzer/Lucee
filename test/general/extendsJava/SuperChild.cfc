component extends="java:java.util.ArrayList" {

	function add( element ) {
		super.add( arguments.element );
		return true;
	}

	function addAt( index, element ) {
		super.add( arguments.index - 1, arguments.element );
		return true;
	}

	function size() {
		return super.size() + 100;
	}

	function callBaseGet( index ) {
		return super.get( arguments.index - 1 );
	}

	function callMissing() {
		return super.noSuchBaseMethod();
	}

	function addNamed( element ) {
		return super.add( element = arguments.element );
	}
}
