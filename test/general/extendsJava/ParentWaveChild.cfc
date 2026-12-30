component implementsJava="lucee.test.extendsjava.ChildWave" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	string function ping() {
		return "super:" & super.ping();
	}
}
