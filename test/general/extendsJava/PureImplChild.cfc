component implementsJava="lucee.test.extendsjava.CallbackBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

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
		return this.probeIsBase( this );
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

	function sameAsCaller( caller ) {
		return createObject( "java", "lucee.test.extendsjava.Id" ).same( this, caller );
	}

}