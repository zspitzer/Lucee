component extends="java:lucee.test.ldev1529.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function read( key ) {
		throw( message = "type boom", type = "java.io.IOException" );
	}

	function raw( key ) {
		throw( message = "raw boom", type = "Application" );
	}

}
