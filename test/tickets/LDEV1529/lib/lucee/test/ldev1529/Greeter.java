package lucee.test.ldev1529;

public interface Greeter {

	String greet();

	default String wave() {
		return "wave-default";
	}

	default String waveTwice() {
		return wave() + "+" + wave();
	}

}