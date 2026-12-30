component extends="java:lucee.test.extendsjava.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function wide() {
		throw( message = "wide boom", type = "Application" );
	}

	function read( key ) {
		throw( message = "narrow boom", type = "Application" );
	}

}
