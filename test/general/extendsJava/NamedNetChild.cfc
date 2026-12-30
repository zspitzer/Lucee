component extends="java:java.util.ArrayList" {

	function onMissingMethod( missingMethodName, missingMethodArguments ) {
		var keys = structKeyList( arguments.missingMethodArguments );
		return "caught-by-net:" & missingMethodName & ":" & listSort( lCase( keys ), "text" );
	}

}
