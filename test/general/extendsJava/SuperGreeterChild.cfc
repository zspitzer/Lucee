component implementsJava="lucee.test.extendsjava.Greeter" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	string function wave() {
		return "super:" & super.wave();
	}
}
