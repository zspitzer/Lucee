package lucee.test.ldev1529;

public abstract class CovariantAbstractBase implements CovariantIface {

	@Override
	public abstract String get();

	public String callGet() {
		return get();
	}

}
