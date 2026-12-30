package lucee.test.extendsjava;

public interface StaticIface {

	String TIMEOUT = "30s";

	static String hello() {
		return "iface-hello";
	}

}
