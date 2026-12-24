component extends="java:lucee.test.ldev1529.AbstractBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	function useHelper() {
		return this.helper();
	}

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		return "caught-by-net:" & missingMethodName;
	}

}