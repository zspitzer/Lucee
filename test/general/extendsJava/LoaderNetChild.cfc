component extends="java:lucee.test.extendsjava.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		return "net:" & missingMethodName;
	}

}
