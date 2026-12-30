package lucee.test.extendsjava;

public interface CallbackBase {

	String secret();

	default boolean probeIsBase( Object probe ) {
		return probe instanceof CallbackBase;
	}
}