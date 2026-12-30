component implementsJava="lucee.test.extendsjava.Greeter" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	function greet() {
		return "hi";
	}

	string function wave() {
		return "cfc-wave";
	}

}
