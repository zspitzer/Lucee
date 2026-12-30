package lucee.test.extendsjava;

import java.io.IOException;

public abstract class LoaderBase {

	protected abstract String read( String key ) throws IOException;

	public String load( String key ) {
		try {
			return read( key );
		}
		catch ( IOException e ) {
			return "recovered: " + e.getMessage();
		}
	}

	// declares nothing: any CFML throw is undeclared from this contract
	protected abstract String raw( String key );

	public String callRaw( String key ) {
		try {
			return raw( key );
		}
		catch ( Throwable t ) {
			return "caught:" + t.getClass().getSimpleName() + ":" + t.getMessage() + "|cause:"
					+ ( t.getCause() == null ? "none" : t.getCause().getClass().getName() );
		}
	}
	protected abstract String wide() throws Exception;

	public String callWide() {
		try {
			return wide();
		}
		catch ( Exception e ) {
			return "recovered-wide:" + e.getClass().getName() + ":" + e.getMessage();
		}
	}


}
