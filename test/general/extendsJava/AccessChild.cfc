component extends="java:lucee.test.extendsjava.AccessBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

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