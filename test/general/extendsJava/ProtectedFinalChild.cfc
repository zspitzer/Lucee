component extends="java:lucee.test.extendsjava.FinalBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	// overrides the base's protected non-final hook — CFML-first, the bridge keeps the base signature
	function openHook() {
		return "open-cfml";
	}

	function callOpen() {
		return this.openHook();
	}

	// protected final: not bridged (cannot override final), but callable — base dispatch runs the real java method
	function callFinal() {
		return this.finalHelper();
	}

}