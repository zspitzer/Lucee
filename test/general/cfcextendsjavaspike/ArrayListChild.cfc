component extends="java:java.util.ArrayList" {

	property name="spikeName";

	function init(spikeName="default") {
		variables.spikeName = arguments.spikeName;
		return this;
	}

	function myMethod() {
		return "cfml-side:" & variables.spikeName;
	}

	function cfmlOnly(n=1) {
		return n * 2;
	}

}