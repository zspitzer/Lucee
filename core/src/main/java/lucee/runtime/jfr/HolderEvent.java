package lucee.runtime.jfr;

@jdk.jfr.Label("Lucee Holder Capacity")
@jdk.jfr.Category({ "Lucee", "Scope" })
@jdk.jfr.Description("Holder construction, growth, resize and pool release on a KeyValueHolder")
public class HolderEvent extends jdk.jfr.Event {

	@jdk.jfr.Label("Kind")
	@jdk.jfr.Description("Struct or scope name the holder belongs to")
	public String kind;

	@jdk.jfr.Label("Site")
	@jdk.jfr.Description("Which holder site ran")
	public String site;

	@jdk.jfr.Label("Capacity")
	@jdk.jfr.Description("Hash slots before the site ran, -1 not applicable")
	public int cap;

	@jdk.jfr.Label("New Capacity")
	@jdk.jfr.Description("Hash slots the site asked for, -1 not applicable")
	public int newCap;

	@jdk.jfr.Label("Count")
	@jdk.jfr.Description("Entry count at the site")
	public int count;

	@jdk.jfr.Label("Floor")
	@jdk.jfr.Description("Growth floor of this holder")
	public int floor;

	@jdk.jfr.Label("Published")
	@jdk.jfr.Description("Holder was published, so the resize built a new snapshot")
	public boolean published;
}
