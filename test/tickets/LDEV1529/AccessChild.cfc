component extends="java:lucee.test.ldev1529.AccessBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function init( secret="s3cret" ) {
		return this;
	}

	function callSuperProt() {
		return super.protectedMethod();
	}

	function callThisProt() {
		return this.protectedMethod();
	}

	function callThisPkg() {
		return this.packageMethod();
	}
}