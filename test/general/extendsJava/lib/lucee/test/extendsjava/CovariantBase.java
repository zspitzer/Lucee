package lucee.test.extendsjava;

public class CovariantBase {

	private final String label;

	public CovariantBase(String label) {
		this.label = label;
	}

	public CovariantBase copy() {
		return new CovariantBase(label);
	}

	public CovariantBase callCopy() {
		return copy();
	}

	public String getLabel() {
		return label;
	}

	public boolean isSame(CovariantBase other) {
		return this == other;
	}

}
