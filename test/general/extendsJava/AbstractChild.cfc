component extends="java:lucee.test.extendsjava.AbstractBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function useHelper() {
		return this.helper();
	}

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		return "caught-by-net:" & missingMethodName;
	}

}