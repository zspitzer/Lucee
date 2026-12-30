component extends="java:lucee.test.extendsjava.WideBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function callDescribe() {
		return this.describe( 1, 2.5, "x" );
	}

}
