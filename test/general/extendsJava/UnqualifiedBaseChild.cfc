component extends="java:java.util.ArrayList" {

	function addPositional() {
		add( "x" );
		return size();
	}

	function addNamed() {
		add( value="x" );
		return size();
	}

}
