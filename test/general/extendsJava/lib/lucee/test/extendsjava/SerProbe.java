package lucee.test.extendsjava;

public class SerProbe {

	public static boolean isRebound(Object proxy) throws Exception {
		Object inner = proxy.getClass().getField("cfc").get(proxy);
		Object bound = Class.forName("lucee.runtime.ComponentImpl").getMethod("getJavaProxy").invoke(inner);
		return bound == proxy;
	}

}
