package lucee.test.extendsjava;

public class StrictBase {

	public final String selected;

	public StrictBase( String s ) { selected = "string"; }
	public StrictBase( int i ) { selected = "int"; }
	public StrictBase( long l ) { selected = "long"; }
	public StrictBase( double d ) { selected = "double"; }
	public StrictBase( float f ) { selected = "float"; }

	public String getSelected() { return selected; }

}
