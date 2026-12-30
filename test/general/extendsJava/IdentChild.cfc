component extends="java:java.util.ArrayList" implementsJava="lucee.test.extendsjava.CallbackBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function init() {
		return this;
	}

	function secret() {
		return "s3cret";
	}

	function getSelf() {
		return this;
	}

	function probeSelf() {
		return probeIsBase( this );
	}

	function callIfSecret() {
		return this.secret();
	}

	function callHelper() {
		return this.helper();
	}

	function helper() {
		return "helper-ok";
	}
}