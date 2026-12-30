component extends="java:java.util.ArrayList" implementsJava="java.util.Comparator" {

	function compare( a, b ) {
		if ( a eq b ) return 0;
		return a gt b ? 1 : -1;
	}

}