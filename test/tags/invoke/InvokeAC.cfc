component {

	public any function target( required string name ) {
		return "got:" & arguments.name;
	}

	// mirrors wheels $invoke: paramless, copies arguments into a struct and
	// cfinvokes via attributeCollection with no component attribute, so the
	// tag resolves the method in the caller (variables) scope
	public any function invoker() {
		arguments.returnVariable = "local.rv";
		if ( StructKeyExists( arguments, "invokeArgs" ) ) {
			arguments.argumentCollection = arguments.invokeArgs;
			StructDelete( arguments, "invokeArgs" );
		}
		local.args = {};
		for ( local.key in arguments ) {
			local.args[ local.key ] = arguments[ local.key ];
		}
		cfinvoke( attributeCollection = local.args );
		if ( StructKeyExists( local, "rv" ) ) {
			return local.rv;
		}
		return "NO-RV";
	}

	public any function locker() {
		local.ac = {};
		local.ac.name = "hello";
		return invoker( method = "target", invokeArgs = local.ac );
	}

	// same no-component shape, but argumentCollection as a direct tag attribute
	public any function directAC() {
		local.ac = { name = "direct" };
		cfinvoke( method = "target", argumentCollection = local.ac, returnVariable = "local.rv" );
		return local.rv;
	}

}
