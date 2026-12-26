component extends="java:lucee.test.ldev1529.WideBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function callDescribe() {
		return this.describe( 1, 2.5, "x" );
	}

}
