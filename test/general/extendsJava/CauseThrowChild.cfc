component extends="java:lucee.test.extendsjava.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function read( key ) {
		throw( message = "cause boom", cause = createObject( "java", "java.io.IOException" ).init( "cause disk gone" ) );
	}

	function raw( key ) {
		throw( message = "raw boom", type = "Application" );
	}

}
