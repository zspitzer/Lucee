component extends="java:lucee.test.ldev1529.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function read( key ) {
		throw( object = createObject( "java", "java.io.IOException" ).init( "disk gone" ) );
	}

	function raw( key ) {
		throw( message = "raw boom", type = "Application" );
	}

}
