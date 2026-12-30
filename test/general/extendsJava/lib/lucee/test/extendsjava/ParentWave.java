package lucee.test.extendsjava;

public interface ParentWave {

	default String ping() {
		return "parent-default";
	}
}
