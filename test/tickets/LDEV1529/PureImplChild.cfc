component implementsJava="lucee.test.ldev1529.CallbackBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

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
		return createObject( "java", "lucee.test.ldev1529.Id" ).same( this, caller );
	}

}