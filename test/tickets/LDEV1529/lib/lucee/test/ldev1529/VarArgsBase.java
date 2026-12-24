package lucee.test.ldev1529;

public class VarArgsBase {

	public final String[] parts;

	public VarArgsBase( String... parts ) {
		this.parts = parts;
	}

	public String[] getParts() {
		return parts;
	}

}