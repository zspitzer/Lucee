component extends="java:lucee.test.extendsjava.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function read( key ) {
		throw( message = "type boom", type = "java.io.IOException" );
	}

	function raw( key ) {
		throw( message = "raw boom", type = "Application" );
	}

}
