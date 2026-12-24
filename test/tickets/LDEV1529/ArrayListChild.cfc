component extends="java:java.util.ArrayList" {

	property name="spikeName";

	function init( spikeName="default" ) {
		variables.spikeName = arguments.spikeName;
		this.add( "seed" );
		return this;
	}

	function myMethod() {
		return "cfml-side:" & variables.spikeName;
	}

	function cfmlOnly( n=1 ) {
		return n * 2;
	}

	function callerMethod() {
		return "via:" & cfmlOnly( 21 ) & ":" & variables.spikeName;
	}

	string function _toString() {
		return "same";
	}

}
