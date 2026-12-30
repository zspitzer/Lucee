package lucee.test.extendsjava;

public class VarArgsFixedBase {

	public final String chosen;

	public VarArgsFixedBase( Object... parts ) {
		this.chosen = "object-varargs";
	}

	public VarArgsFixedBase( String first, Object... rest ) {
		this.chosen = "fixed+varargs:" + first;
	}

	public String getChosen() {
		return chosen;
	}

}
