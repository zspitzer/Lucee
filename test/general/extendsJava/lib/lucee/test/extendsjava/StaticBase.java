package lucee.test.extendsjava;

public class StaticBase implements StaticIface {

	public static String OPEN = "open";
	protected static String HALF = "half";
	static String PKG = "pkg";
	private static String HIDDEN = "hidden";
	protected static final String PROTECTED_CONST = "prot-const";
	public static String WRITABLE = "writable";

	public String instField = "inst-field";

	public static String getDefault() {
		return "getter-default";
	}

	public static int parse(String s) {
		return Integer.parseInt(s);
	}


	public static int sub( int a, int b ) {
		return a - b;
	}
	protected static String protCall() {
		return "prot-call";
	}

	public static String clash() {
		return "java-clash";
	}

	public String instanceOnly() {
		return "instance";
	}

}
