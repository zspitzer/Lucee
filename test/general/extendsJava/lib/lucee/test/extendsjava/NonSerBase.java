package lucee.test.extendsjava;

import java.io.Serializable;

public class NonSerBase implements Serializable {

	private static final long serialVersionUID = 1L;

	public final Object lock = new Object();

}
