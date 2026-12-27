package lucee.test.ldev1529;

public abstract class AbstractBase {

	public abstract String doWork();

	public String run() {
		return doWork();
	}

	public String helper() {
		return "helper";
	}

}