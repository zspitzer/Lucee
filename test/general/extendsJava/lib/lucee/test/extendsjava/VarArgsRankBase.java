package lucee.test.extendsjava;

public class VarArgsRankBase {

	public final String chosen;

	public VarArgsRankBase( Object... parts ) {
		this.chosen = "object-varargs";
	}

	public VarArgsRankBase( String... parts ) {
		this.chosen = "string-varargs";
	}

	public String getChosen() {
		return chosen;
	}

}
