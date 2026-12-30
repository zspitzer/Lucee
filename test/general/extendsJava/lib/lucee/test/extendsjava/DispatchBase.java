package lucee.test.extendsjava;

public class DispatchBase {

	private String last = "none";

	public String setFlag( boolean flag ) {
		last = "flag:" + flag;
		return last;
	}

	public String setCount( int count ) {
		last = "count:" + count;
		return last;
	}
	public String useCallback( CallbackBase cb ) {
		return "cb:" + cb.secret();
	}


	public String getLast() {
		return last;
	}
}
