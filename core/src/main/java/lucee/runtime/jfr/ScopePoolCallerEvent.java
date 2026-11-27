package lucee.runtime.jfr;

@jdk.jfr.Label("Lucee Scope Pool Caller")
@jdk.jfr.Category({ "Lucee", "Scope" })
@jdk.jfr.Description("Sampled stack capture of a scope pool site")
@jdk.jfr.StackTrace(true)
public class ScopePoolCallerEvent extends jdk.jfr.Event {

	@jdk.jfr.Label("Site")
	public String site;

	@jdk.jfr.Label("Kind")
	public String kind;

	@jdk.jfr.Label("Pooled")
	public boolean pooled;

	@jdk.jfr.Label("Pool Size")
	public int poolSize;

	@jdk.jfr.Label("Pool Cap")
	public int poolCap;

	@jdk.jfr.Label("Hint")
	public int hint;

	@jdk.jfr.Label("Reject")
	public int reject;
}
