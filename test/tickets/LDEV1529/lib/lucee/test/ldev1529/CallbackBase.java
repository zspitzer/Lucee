package lucee.test.ldev1529;

public interface CallbackBase {

	String secret();

	default boolean probeIsBase( Object probe ) {
		return probe instanceof CallbackBase;
	}
}