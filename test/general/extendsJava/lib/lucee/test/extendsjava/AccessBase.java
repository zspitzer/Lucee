package lucee.test.extendsjava;

public abstract class AccessBase {

	private final String secret;

	protected AccessBase( String secret ) {
		this.secret = secret;
	}

	public String publicMethod() {
		return "pub:" + secret;
	}

	protected String protectedMethod() {
		return "prot:" + secret;
	}

	String packageMethod() {
		return "pkg:" + secret;
	}

	public String secret() {
		return secret;
	}
}