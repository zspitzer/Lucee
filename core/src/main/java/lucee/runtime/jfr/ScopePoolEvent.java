package lucee.runtime.jfr;

@jdk.jfr.Label("Lucee Scope Pool")
@jdk.jfr.Category({ "Lucee", "Scope" })
@jdk.jfr.Description("Scope and PageContext pool borrow, recycle and refuse")
public class ScopePoolEvent extends jdk.jfr.Event {

	@jdk.jfr.Label("Site")
	@jdk.jfr.Description("Which pool site ran")
	public String site;

	@jdk.jfr.Label("Kind")
	@jdk.jfr.Description("arg, local or pagecontext")
	public String kind;

	@jdk.jfr.Label("Pooled")
	@jdk.jfr.Description("The pool served the object; false means it was constructed fresh")
	public boolean pooled;

	@jdk.jfr.Label("Pool Size")
	@jdk.jfr.Description("Entries held by this pool after the site ran")
	public int poolSize;

	@jdk.jfr.Label("Pool Cap")
	@jdk.jfr.Description("Capacity of the pool array or the configured pool max")
	public int poolCap;

	@jdk.jfr.Label("Hint")
	@jdk.jfr.Description("Argument sizeHint at borrow, -1 absent")
	public int hint;

	@jdk.jfr.Label("Reject")
	@jdk.jfr.Description("0 accepted, 1 refused because bound, 2 refused because pool full, 3 refused for a timeout stack trace, 4 refused because still referenced by children, -1 not a recycle")
	public int reject;
}
