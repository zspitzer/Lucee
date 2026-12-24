component extends="java:lucee.test.ldev1529.FinalBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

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