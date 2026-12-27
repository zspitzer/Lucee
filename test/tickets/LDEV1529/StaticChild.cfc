component extends="java:lucee.test.ldev1529.StaticBase" javaSettings='{ "loadPaths": [ "./lib/LDEV1529.jar" ] }' {

	static {
		static.LIMIT = 10;
		static.OPEN = "cfml-open";
	}

	static function clash() {
		return "cfml-clash";
	}

}
