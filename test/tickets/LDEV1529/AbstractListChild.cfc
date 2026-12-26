component extends="java:java.util.AbstractList" {

	function get( index ) {
		return "item-" & index;
	}

	function size() {
		return 3;
	}

}
