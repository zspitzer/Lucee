package lucee.runtime.jfr;

@jdk.jfr.Label("Lucee Holder Capacity Caller")
@jdk.jfr.Category({ "Lucee", "Scope" })
@jdk.jfr.Description("Sampled stack capture of a holder capacity site")
@jdk.jfr.StackTrace(true)
public class HolderCallerEvent extends jdk.jfr.Event {

	@jdk.jfr.Label("Kind")
	@jdk.jfr.Description("Struct or scope name the holder belongs to")
	public String kind;

	@jdk.jfr.Label("Site")
	public String site;

	@jdk.jfr.Label("Capacity")
	public int cap;

	@jdk.jfr.Label("New Capacity")
	public int newCap;

	@jdk.jfr.Label("Count")
	public int count;

	@jdk.jfr.Label("Floor")
	public int floor;

	@jdk.jfr.Label("Published")
	public boolean published;
}
