component implementsJava="java.io.Closeable" {

	function close() {
		throw( object = createObject( "java", "java.io.IOException" ).init( "iface disk gone" ) );
	}

}
