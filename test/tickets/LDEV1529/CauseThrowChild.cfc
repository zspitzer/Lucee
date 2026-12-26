component extends="java:lucee.test.ldev1529.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function read( key ) {
		throw( message = "cause boom", cause = createObject( "java", "java.io.IOException" ).init( "cause disk gone" ) );
	}

	function raw( key ) {
		throw( message = "raw boom", type = "Application" );
	}

}
