component extends="java:lucee.test.ldev1529.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function wide() {
		throw( message = "wide boom", type = "Application" );
	}

	function read( key ) {
		throw( message = "narrow boom", type = "Application" );
	}

}
