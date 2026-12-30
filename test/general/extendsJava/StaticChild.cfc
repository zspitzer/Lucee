component extends="java:lucee.test.extendsjava.StaticBase" javaSettings='{ "loadPaths": [ "./lib/extendsJava.jar" ] }' {

	static {
		static.LIMIT = 10;
		static.OPEN = "cfml-open";
	}

	static function clash() {
		return "cfml-clash";
	}

	private static function SECRET() {
		return "cfml-secret";
	}

}
