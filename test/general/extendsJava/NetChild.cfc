component extends="java:java.util.ArrayList" {

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		return "caught-by-net:" & missingMethodName;
	}

}
