<cfcomponent>
	<!--- tag syntax on purpose: the script transformer hardcodes passByRef=true and only stores
		inline arg attributes as metadata, so passby="value" is ONLY honored via cfargument --->
	<cffunction name="mutArrayByValue">
		<cfargument name="arr" type="array" passby="value">
		<cfset arrayAppend( arguments.arr, "MUT" )>
	</cffunction>

	<!--- tag syntax carries required/castTo attributes that script declarations cannot express, so
		this is the only way to reach the throw-mid-fill path through resolve(). the return struct is
		built from arguments.<name> so a value that never got published shows up as a missing variable
		rather than being silently absent from the result --->
	<cffunction name="earlierTag" returntype="struct">
		<cfargument name="a" type="string" default="AA">
		<cfargument name="b" type="string" default="#a#">
		<cfreturn { a: arguments.a, b: arguments.b }>
	</cffunction>

	<cffunction name="requiredAfterDefault" returntype="struct">
		<cfargument name="a" type="string" default="AA">
		<cfargument name="b" type="string" required="true">
		<cfreturn { a: arguments.a, b: arguments.b }>
	</cffunction>

	<cffunction name="castThrowsAfterDefault" returntype="struct">
		<cfargument name="a" type="string" default="AA">
		<cfargument name="b" type="numeric" default="notanumber">
		<cfreturn { a: arguments.a, b: arguments.b }>
	</cffunction>
</cfcomponent>
