component extends="java:lucee.test.ldev1529.LoaderBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		return "net:" & missingMethodName;
	}

}
