package lucee.test.extendsjava;

public class WideBase {

	protected WideBase() {}

	protected String describe( long a, double b, Object tail ) {
		return a + ":" + b + ":" + tail;
	}

	public String callDescribeFromBase() {
		return describe( 1L, 2.5d, "x" );
	}

}
