package lucee.test.ldev1529;

public interface StaticIface {

	String TIMEOUT = "30s";

	static String hello() {
		return "iface-hello";
	}

}
