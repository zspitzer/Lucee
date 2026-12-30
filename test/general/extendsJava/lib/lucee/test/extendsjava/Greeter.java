package lucee.test.extendsjava;

public interface Greeter {

	String greet();

	default String wave() {
		return "wave-default";
	}

	default String waveTwice() {
		return wave() + "+" + wave();
	}

}