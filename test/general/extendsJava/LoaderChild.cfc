component extends="java:lucee.test.extendsjava.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function read( key ) {
		throw( object = createObject( "java", "java.io.IOException" ).init( "disk gone" ) );
	}

	function raw( key ) {
		throw( message = "raw boom", type = "Application" );
	}

}
