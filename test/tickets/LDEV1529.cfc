component extends="org.lucee.cfml.test.LuceeTestCase" {

	function run( testResults, testBox ) {
		describe( "LDEV-1529 component extends java class", function() {

			it( title="new returns a wrapper that is-a the java base", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				expect( arr.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
				expect( isInstanceOf( arr, "java.util.ArrayList" ) ).toBeTrue();
				expect( isInstanceOf( arr, "java.util.List" ) ).toBeTrue();
			} );

			it( title="java base methods dispatch from CFML", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				arr.add( "one" );
				arr.add( "two" );
				expect( arr.size() ).toBe( 3 );
				expect( arr.get( 0 ) ).toBe( "seed" );
			} );

			it( title="CFML methods and state live on the component side", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				expect( arr.myMethod() ).toBe( "cfml-side:default" );
				expect( arr.callerMethod() ).toBe( "via:42:default" );
				arr.spikeName = "mutated";
				expect( arr.spikeName ).toBe( "mutated" );
			} );


			it( title="named args that cannot bind to the base ctor fail loud", body=function( currentSpec ) {
				var msg = "";
				try {
					new LDEV1529.ArrayListChild( spikeName="probe" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "constructor", msg ) > 0 ).toBeTrue();
			} );

			it( title="named args reach the super ctor in init's declared order", body=function( currentSpec ) {
				var t = new LDEV1529.ThreadChild( name="worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="named args reach the super ctor with no init — call order", body=function( currentSpec ) {
				var t = new LDEV1529.NoInitThread( name="worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="named arguments reach CFML functions on the wrapper", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				expect( arr.cfmlOnly( n=4 ) ).toBe( 8 );
			} );

			it( title="component castable delegates to the inner component", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				expect( toString( arr ) ).toBe( "same" );
			} );

			it( title="constructor arguments reach the java super constructor", body=function( currentSpec ) {
				var sdf = new LDEV1529.SDFChild( "yyyy-MM-dd" );
				expect( sdf.toPattern() ).toBe( "yyyy-MM-dd" );
				var t = new LDEV1529.ThreadChild( "worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="no init: positional args still reach the super constructor", body=function( currentSpec ) {
				var t = new LDEV1529.NoInitThread( "worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="a varargs-only super ctor packs the tail", body=function( currentSpec ) {
				var v = new LDEV1529.VarArgsChild( "a", "b" );
				expect( arrayLen( v.getParts() ) ).toBe( 2 );
				expect( v.getParts()[ 2 ] ).toBe( "b" );
			} );

			it( title="varargs super ctor selection picks the most specific component type", body=function( currentSpec ) {
				expect( new LDEV1529.VarArgsRankChild( "a", "b" ).getChosen() ).toBe( "string-varargs" );
			} );

			it( title="varargs super ctor selection prefers more fixed parameters on a tie", body=function( currentSpec ) {
				expect( new LDEV1529.VarArgsFixedChild( "a", "b" ).getChosen() ).toBe( "fixed+varargs:a" );
			} );


			it( title="createObject component path returns the wrapper too", body=function( currentSpec ) {
				var arr = createObject( "component", "LDEV1529.ArrayListChild" );
				arr.add( "one" );
				expect( arr.size() ).toBe( 1 );
				expect( arr.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
			} );

			it( title="implementsJava interfaces are on the wrapper", body=function( currentSpec ) {
				var arr = new LDEV1529.ImplementsChild();
				expect( isInstanceOf( arr, "java.util.RandomAccess" ) ).toBeTrue();
				expect( isInstanceOf( arr, "java.util.ArrayList" ) ).toBeTrue();
			} );

			it( title="java interface as base fails with the implements hint", body=function( currentSpec ) {
				var msg = "";
				try {
					new LDEV1529.BadInterfaceChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "use the implements attribute", msg ) > 0 ).toBeTrue();
			} );

			it( title="a protected final base method does not break class generation", body=function( currentSpec ) {
				var child = new LDEV1529.ProtectedFinalChild();
				// protected non-final hook: bridged, and the CFML-first override wins
				expect( child.callOpen() ).toBe( "open-cfml" );
				// protected final: not bridged (cannot override final), but callable — base dispatch runs the real java method
				expect( child.callFinal() ).toBe( "final-ok" );
			} );


			it( title="the java-factory path is equivalent to new: loadInstance runs init", body=function( currentSpec ) {
				var cdi = createObject( "java", "lucee.transformer.library.ClassDefinitionImpl" );
				var objClass = createObject( "java", "java.lang.Object" ).getClass();
				var clazz = cdi.cfmlToClass( "LDEV1529.ArrayListChild", objClass );
				var inst = createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( clazz );
				expect( inst.myMethod() ).toBe( "cfml-side:default" );
				inst.add( "x" );
				expect( inst.size() ).toBe( 2 );
			} );

			it( title="init's base state is visible on the new'd wrapper", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				expect( arr.size() ).toBe( 1 );
			} );
			it( title="equals is the java base's element-wise contract, not a CFC data walk", body=function( currentSpec ) {
				var a = new LDEV1529.ArrayListChild();
				a.spikeName = "left";
				a.add( "x" );
				var b = new LDEV1529.ArrayListChild();
				b.spikeName = "right";
				b.add( "x" );
				expect( a.spikeName ).toBe( "left" );
				expect( b.spikeName ).toBe( "right" );
				// AbstractList.equals walks base elements; CFC-side state is invisible to it
				expect( a.equals( b ) ).toBeTrue();
				b.add( "y" );
				expect( a.equals( b ) ).toBeFalse();
			} );
			it( title="equals/hashCode are inherited from the java base; only the unwrapped inner data-walks", body=function( currentSpec ) {
				var a = new LDEV1529.ArrayListChild();
				var b = new LDEV1529.ArrayListChild();
				a.add( "x" );
				b.add( "x" );
				a.spikeName = "left";
				b.spikeName = "right";
				var objClass = createObject( "java", "java.lang.Class" ).forName( "java.lang.Object" );
				expect( a.getClass().getMethod( "equals", [ objClass ] ).getDeclaringClass().getName() ).toBe( "java.util.ArrayList" );
				expect( a.getClass().getMethod( "hashCode", [] ).getDeclaringClass().getName() ).toBe( "java.util.ArrayList" );
				expect( a.equals( b ) ).toBeTrue();
				expect( a.hashCode() ).toBe( b.hashCode() );
				var map = createObject( "java", "java.util.HashMap" ).init();
				map.put( a, "found" );
				expect( map.get( b ) ).toBe( "found" );
				// the unwrapped inner ComponentImpl still uses StructSupport's CFC data-walk
				var innerA = a.getClass().getMethod( "getComponent", [] ).invoke( a, [] );
				var innerB = b.getClass().getMethod( "getComponent", [] ).invoke( b, [] );
				expect( innerA.equals( innerB ) ).toBeFalse();
			} );
			it( title="java serialization round-trips the wrapper, base state and rebinds javaProxy", body=function( currentSpec ) {
				var a = new LDEV1529.ArrayListChild();
				a.add( "x" );
				a.spikeName = "left";
				var baos = createObject( "java", "java.io.ByteArrayOutputStream" ).init();
				createObject( "java", "java.io.ObjectOutputStream" ).init( baos ).writeObject( a );
				var bais = createObject( "java", "java.io.ByteArrayInputStream" ).init( baos.toByteArray() );
				var ois = createObject( "java", "lucee.runtime.converter.JavaConverter$ObjectInputStreamImpl" ).init( a.getClass().getClassLoader(), bais );
				var b = ois.readObject();
				expect( isInstanceOf( b, "java.util.ArrayList" ) ).toBeTrue();
				expect( b.size() ).toBe( 2 );
				expect( b.get( 0 ) ).toBe( "seed" );
				expect( b.get( 1 ) ).toBe( "x" );
				expect( b.spikeName ).toBe( "left" );
				b.add( "y" );
				expect( b.size() ).toBe( 3 );
				var probeClass = new LDEV1529.LoaderChild().getClass().getClassLoader().loadClass( "lucee.test.ldev1529.SerProbe" );
				expect( createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( probeClass ).isRebound( b ) ).toBeTrue();
			} );

			it( title="cfml rehydration is lossy on a java-extends wrapper: CFC scopes survive, java base state does not", body=function( currentSpec ) {
				var a = new LDEV1529.ArrayListChild();
				var md5 = createObject( "java", "lucee.runtime.type.util.ComponentUtil" ).md5( a );
				var wire = 'evaluateComponent("test.tickets.LDEV1529.ArrayListChild","' & md5 & '",{"SPIKENAME":"left"},{"SPIKENAME":"default"})';
				var pc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
				var b = new "lucee.runtime.interpreter.CFMLExpressionInterpreter"( false ).interpret( pc, wire );
				expect( isInstanceOf( b, "java.util.ArrayList" ) ).toBeTrue();
				expect( b.spikeName ).toBe( "left" );
				expect( b.size() ).toBe( 0 );
			} );

			it( title="cfml serialize round-trips a java-extends wrapper via evaluateJava without losing base state", body=function( currentSpec ) {
				var a = new LDEV1529.ArrayListChild();
				a.add( "x" );
				a.spikeName = "left";
				var wire = serialize( a );
				expect( left( wire, 13 ) ).toBe( "evaluateJava(" );
				var pc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
				var b = new "lucee.runtime.interpreter.CFMLExpressionInterpreter"( false ).interpret( pc, wire );
				expect( isInstanceOf( b, "java.util.ArrayList" ) ).toBeTrue();
				expect( b.size() ).toBe( 2 );
				expect( b.get( 0 ) ).toBe( "seed" );
				expect( b.get( 1 ) ).toBe( "x" );
				expect( b.spikeName ).toBe( "left" );
				var probeClass = new LDEV1529.LoaderChild().getClass().getClassLoader().loadClass( "lucee.test.ldev1529.SerProbe" );
				expect( createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( probeClass ).isRebound( b ) ).toBeTrue();
				var g = new LDEV1529.GreeterChild();
				g.greeting = "hi";
				expect( serialize( g ) ).toInclude( "evaluateComponent" );
			} );

			it( title="stringification needs a String-typed _toString: base toString, missing and any-typed are loud", body=function( currentSpec ) {
				var list = new LDEV1529.PlainChild();
				expect( list.toString() ).toBe( "[]" );
				var msg = "";
				try {
					toString( list );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "Can't cast Component [PlainChild] to String" );
				msg = "";
				try {
					var s = "x" & list;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "Can't cast Component [PlainChild] to String" );
				var anyChild = new LDEV1529.AnyToStringChild();
				msg = "";
				try {
					toString( anyChild );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "Can't cast Component [AnyToStringChild] to String" );
				var same1 = new LDEV1529.ArrayListChild();
				var same2 = new LDEV1529.ArrayListChild();
				expect( same1 == same2 ).toBeTrue();
			} );

			it( title="a CFC size() override serves the base's abstract int size() java-side", body=function( currentSpec ) {
				var l = new LDEV1529.AbstractListChild();
				expect( l.size() ).toBe( 3 );
				expect( l.getClass().getMethod( "size", [] ).invoke( l, [] ) ).toBe( 3 );
				expect( l.toString() ).toBe( "[item-0, item-1, item-2]" );
			} );

			it( title="a CFML override returning this serves a base's covariant return java-side", body=function( currentSpec ) {
				var c = new LDEV1529.CovariantChild( "tag" );
				var copy = c.callCopy();
				expect( isInstanceOf( copy, "lucee.test.ldev1529.CovariantBase" ) ).toBeTrue();
				expect( copy.getLabel() ).toBe( "tag" );
				expect( copy.isSame( c ) ).toBeTrue();
			} );

			it( title="a CFML member serving a covariant abstract base method keeps the source slot", body=function( currentSpec ) {
				var c = new LDEV1529.CovariantAbstractChild();
				expect( c.callGet() ).toBe( "cfc-get" );
				expect( c.get() ).toBe( "cfc-get" );
			} );

			it( title="secondary conversions return the same bound wrapper per contract", body=function( currentSpec ) {
				var sys = createObject( "java", "java.lang.System" );
				var arr = new LDEV1529.ArrayListChild();
				var r1 = createDynamicProxy( arr, [ "java.lang.Runnable" ] );
				var r2 = createDynamicProxy( arr, [ "java.lang.Runnable" ] );
				expect( sys.identityHashCode( r1 ) == sys.identityHashCode( r2 ) ).toBeTrue();
				expect( sys.identityHashCode( r1 ) == sys.identityHashCode( arr ) ).toBeFalse();
				var serial = createDynamicProxy( arr, [ "java.io.Serializable" ] );
				expect( sys.identityHashCode( serial ) == sys.identityHashCode( arr ) ).toBeTrue();
				var c = new LDEV1529.CloseableChild();
				var cl1 = createDynamicProxy( c, [ "java.io.Closeable" ] );
				var cl2 = createDynamicProxy( c, [ "java.io.Closeable" ] );
				expect( sys.identityHashCode( cl1 ) == sys.identityHashCode( cl2 ) ).toBeTrue();
				var run1 = createDynamicProxy( c, [ "java.lang.Runnable" ] );
				var run2 = createDynamicProxy( c, [ "java.lang.Runnable" ] );
				expect( sys.identityHashCode( run1 ) == sys.identityHashCode( run2 ) ).toBeTrue();
				expect( sys.identityHashCode( run1 ) == sys.identityHashCode( cl1 ) ).toBeFalse();
			} );

			it( title="a targetless componentToClass ignores contract-specific extra proxies", body=function( currentSpec ) {
				var plain = new LDEV1529.PureCfc();
				createDynamicProxy( plain, [ "java.lang.Runnable" ] );
				var runnable = createObject( "java", "java.lang.Class" ).forName( "java.lang.Runnable" );
				expect( runnable.isAssignableFrom( plain.getClass() ) ).toBeFalse();
			} );

			it( title="dispatch-not-found error names the java base and the arity tried", body=function( currentSpec ) {
				var p = new LDEV1529.PlainChild();
				var msg = "";
				try {
					p.nosuch();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "Component [LDEV1529.PlainChild] has no public function with name [nosuch] with 0 argument(s)" );
				expect( msg ).toInclude( "the Java base [java.util.ArrayList] cannot serve it either" );
				msg = "";
				try {
					p.nosuch( "a", "b" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "with 2 argument(s)" );
				expect( msg ).toInclude( "the Java base [java.util.ArrayList] cannot serve it either" );
				msg = "";
				try {
					p.nosuch( foo="a" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "with 1 named argument(s)" );
				expect( msg ).toInclude( "the Java base [java.util.ArrayList] cannot serve it either" );
			} );


			it( title="statics via :: resolve CFML statics first, then java base fields", body=function( currentSpec ) {
				expect( LDEV1529.StaticChild::LIMIT ).toBe( 10 );
				expect( LDEV1529.StaticChild::OPEN ).toBe( "cfml-open" );
				expect( LDEV1529.StaticChild::WRITABLE ).toBe( "writable" );
				expect( LDEV1529.StaticChild::PROTECTED_CONST ).toBe( "prot-const" );
				var name = "WRITABLE";
				expect( LDEV1529.StaticChild::[ name ] ).toBe( "writable" );
			} );

			it( title="statics via :: expose public and protected only, miss names the java base", body=function( currentSpec ) {
				var msg = "";
				try {
					var p = LDEV1529.StaticChild::PKG;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[PKG]" );
				msg = "";
				try {
					var h = LDEV1529.StaticChild::HIDDEN;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[HIDDEN]" );
				msg = "";
				try {
					var n = LDEV1529.StaticChild::NOSUCH;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "the Java base [lucee.test.ldev1529.StaticBase] cannot serve it either" );
			} );

			it( title="statics via :: resolve java static getters, methods, and interface statics", body=function( currentSpec ) {
				expect( LDEV1529.StaticChild::DEFAULT ).toBe( "getter-default" );
				expect( toString( LDEV1529.StaticChild::parse( "42" ) ) ).toBe( "42" );
				expect( LDEV1529.StaticChild::protCall() ).toBe( "prot-call" );
				expect( LDEV1529.StaticChild::clash() ).toBe( "cfml-clash" );
				expect( LDEV1529.StaticChild::hello() ).toBe( "iface-hello" );
				expect( LDEV1529.StaticChild::TIMEOUT ).toBe( "30s" );
			} );

			it( title="statics via :: skip class, instance fields and instance methods", body=function( currentSpec ) {
				var msg = "";
				try {
					var c = LDEV1529.StaticChild::class;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[class]" );
				msg = "";
				try {
					var f = LDEV1529.StaticChild::instField;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[instField]" );
				msg = "";
				try {
					var m = LDEV1529.StaticChild::instanceOnly();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[instanceOnly]" );
			} );

			it( title="statics via :: resolve implementsJava interface fields and methods", body=function( currentSpec ) {
				expect( LDEV1529.StaticIfaceChild::TIMEOUT ).toBe( "30s" );
				expect( LDEV1529.StaticIfaceChild::hello() ).toBe( "iface-hello" );
			} );

			it( title="statics via :: fall back through a CFML base to its java base", body=function( currentSpec ) {
				expect( LDEV1529.StaticGrandChild::LIMIT ).toBe( 10 );
				expect( LDEV1529.StaticGrandChild::WRITABLE ).toBe( "writable" );
				expect( LDEV1529.StaticGrandChild::parse( "7" ) == 7 ).toBeTrue();
			} );

			it( title="java statics are read-only through ::", body=function( currentSpec ) {
				var msg = "";
				try {
					LDEV1529.StaticChild::WRITABLE = "changed";
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "WRITABLE" );
				expect( LDEV1529.StaticChild::WRITABLE ).toBe( "writable" );
			} );

			it( title="named java static args fail loud when the compiled class has no parameter names", body=function( currentSpec ) {
				var msg = "";
				try {
					LDEV1529.ThreadChild::sleep( millis = 1 );
				}
				catch ( any e ) {
					msg = e.message ?: "";
				}
				expect( msg ).toInclude( "parameter names are not available" );
			} );

			it( title=":: struct surface exposes java static fields, not getter methods, and binds named args", body=function( currentSpec ) {
				var scope = getComponentStaticScope( "LDEV1529.StaticChild" );
				expect( structKeyExists( scope, "WRITABLE" ) ).toBeTrue();
				expect( structKeyExists( scope, "DEFAULT" ) ).toBeFalse();
				expect( structFind( scope, "WRITABLE" ) ).toBe( "writable" );
				expect( listFindNoCase( structKeyList( scope ), "WRITABLE" ) > 0 ).toBeTrue();
				expect( listFindNoCase( structKeyList( scope ), "DEFAULT" ) ).toBe( 0 );
				expect( arrayFind( structValueArray( scope ), "writable" ) > 0 ).toBeTrue();
				expect( structCount( scope ) > 0 ).toBeTrue();
				expect( LDEV1529.StaticChild::sub( b=3, a=10 ) ).toBe( 7 );
			} );

			it( title="statics via :: are not instance members", body=function( currentSpec ) {
				var f = new LDEV1529.StaticChild();
				var msg = "";
				try {
					var v = f.WRITABLE;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg.length() > 0 ).toBeTrue();
			} );

			it( title="getBaseAbsName and duplicate keep the java base metadata", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				var m = arr.getClass().getMethod( "getBaseAbsName", [] );
				expect( m.invoke( arr, [] ) ).toBe( "java:java.util.ArrayList" );
				var dup = duplicate( arr );
				var compClass = createObject( "java", "lucee.runtime.ComponentImpl" ).getClass();
				var dm = compClass.getMethod( "getBaseAbsName", [] );
				expect( dm.invoke( dup, [] ) ).toBe( "java:java.util.ArrayList" );
				var sm = compClass.getMethod( "getJavaSuperClass", [] );
				expect( sm.invoke( dup, [] ).getName() ).toBe( "java.util.ArrayList" );
				expect( isInstanceOf( dup, "java.util.ArrayList" ) ).toBeTrue();
			} );

			it( title="named args reach onMissingMethod", body=function( currentSpec ) {
				var c = new LDEV1529.NamedNetChild();
				expect( c.nosuch( foo="bar", baz="qux" ) ).toBe( "caught-by-net:nosuch:baz,foo" );
			} );

			it( title="unqualified base calls resolve positionally; named-arg unqualified base calls fail loud", body=function( currentSpec ) {
				var c = new LDEV1529.UnqualifiedBaseChild();
				expect( c.addPositional() ).toBe( 1 );
				var msg = "";
				try {
					c.addNamed();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "No matching function [add] found" );
			} );

			it( title="maven-scoped javasettings resolve the base class", body=function( currentSpec ) {
				var f = new LDEV1529.MavenLiqpChild();
				expect( f.getClass().getSuperclass().getName() ).toBe( "liqp.filters.Filter" );
				expect( f.getName() ).toBe( "b" );
			} );

			it( title="a CFML member serving an interface contract keeps the declared signature", body=function( currentSpec ) {
				var c = new LDEV1529.CmpChild();
				expect( isInstanceOf( c, "java.util.Comparator" ) ).toBeTrue();
				var objClass = createObject( "java", "java.lang.Object" ).getClass();
				var cm = c.getClass().getMethod( "compare", [ objClass, objClass ] );
				expect( cm.getReturnType().getName() ).toBe( "int" );
				expect( c.compare( "b", "a" ) ).toBe( 1 );
				c.add( "b" );
				c.add( "a" );
				c.add( "c" );
				c.sort( c );
				expect( c.toString() ).toBe( "[a, b, c]" );
			} );


			it( title="a CFC extending a java base serves the base's interface abstract with typed params", body=function( currentSpec ) {
				var e = new LDEV1529.AiEngineChild();
				// 0-arg getters erase alike on params, so CFML-side works either way; the declared
				// return is the java-side case — the next test
				expect( arrayLen( e.getModels() ) ).toBe( 0 );
				// the base's final 1-arg createSession calls the 6-arg abstract; the CFC's 6-arg is
				// bridged with the declared signature and serves it, so no AbstractMethodError
				expect( isNull( e.createSession( "hi" ) ) ).toBeTrue();
			} );

			it( title="a 0-arg interface abstract the CFC serves is callable java-side (base template method)", body=function( currentSpec ) {
				var e = new LDEV1529.AiEngineChild();
				// The base's getModels(List) template calls getModels() — a java-side invoke on the
				// wrapper. The CFC's 0-arg getModels must carry the declared List return: the cfml-first
				// loose Object bridge would claim the slot and dedupe the declared delegate away, leaving
				// the abstract open -> AbstractMethodError. Returns the CFC's [] (not the sentinel), so
				// the template routed to the CFC's getModels().
				var result = e.getModels( [ "sentinel" ] );
				expect( arrayLen( result ) ).toBe( 0 );
			} );
			it( title="a protected base method with wide primitive params generates a verifiable bridge", body=function( currentSpec ) {
				var w = new LDEV1529.WideChild();
				expect( w.callDescribe() ).toBe( "1:2.5:x" );
				// exercise the generated protected bridge itself
				var longClass = createObject( "java", "java.lang.Long" ).TYPE;
				var doubleClass = createObject( "java", "java.lang.Double" ).TYPE;
				var objClass = createObject( "java", "java.lang.Object" ).getClass();
				var m = w.getClass().getMethod( "describe", [ longClass, doubleClass, objClass ] );
				expect( m.invoke( w, [ 1, 2.5, "x" ] ) ).toBe( "1:2.5:x" );
			} );

			it( title="a CFML function overrides a default interface method java-side", body=function( currentSpec ) {
				var g = new LDEV1529.GreeterOverrideChild();
				// the java-side invokeinterface: waveTwice's default body calls Greeter.wave()
				// on the proxy, so the CFC override must own the slot the JVM dispatches to
				expect( g.waveTwice() ).toBe( "cfc-wave+cfc-wave" );
			} );

			it( title="a default method from the java base's interfaces resolves from CFML", body=function( currentSpec ) {
				var l = new LDEV1529.AbstractListChild();
				expect( isInstanceOf( l.spliterator(), "java.util.Spliterator" ) ).toBeTrue();
			} );


			it( title="strict ctor fit: exact and widening pick the base ctor, coercion rejects", body=function( currentSpec ) {
				expect( new LDEV1529.StrictChild( "x" ).getSelected() ).toBe( "string" );
				expect( new LDEV1529.StrictChild( 5 ).getSelected() ).toBe( "long" );
				expect( new LDEV1529.StrictChild( 5.5 ).getSelected() ).toBe( "double" );
				expect( new LDEV1529.LongOnlyChild( 5 ).which() ).toBe( "long" );
				// CFML integer is a Long: it fits int by the ruling
				expect( isInstanceOf( new LDEV1529.IntOnlyChild( 5 ), "lucee.test.ldev1529.IntOnlyBase" ) ).toBeTrue();
				var msg = "";
				try {
					new LDEV1529.IntOnlyChild( "5" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "constructor", msg ) > 0 ).toBeTrue();
				msg = "";
				try {
					new LDEV1529.FloatOnlyChild( 1.5 );
				}
				catch ( any e ) {
					msg = e.message;
				}
				// double -> float is narrowing: rejected
				expect( findNoCase( "constructor", msg ) > 0 ).toBeTrue();
			} );

			it( title="a base with only private ctors fails loud", body=function( currentSpec ) {
				var msg = "";
				try {
					new LDEV1529.PrivateCtorChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "no public or protected constructor", msg ) > 0 ).toBeTrue();
			} );

			it( title="extends java.lang.Object is rejected", body=function( currentSpec ) {
				var msg = "";
				try {
					new LDEV1529.ObjectBaseChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "not a valid base", msg ) > 0 ).toBeTrue();
			} );

			it( title="overriding a public final base method fails loud at load", body=function( currentSpec ) {
				var msg = "";
				try {
					new LDEV1529.FinalCollisionChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "final method", msg ) > 0 ).toBeTrue();
				expect( findNoCase( "ping", msg ) > 0 ).toBeTrue();
			} );

			it( title="getClass keeps its fallback when an onMissingMethod net exists", body=function( currentSpec ) {
				var c = new LDEV1529.NetChild();
				expect( c.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
				expect( findNoCase( "caught-by-net", c.getClass().getName() ) ).toBe( 0 );
				expect( c.nosuch() ).toBe( "caught-by-net:nosuch" );
			} );

			it( title="arr[1] stays a member get, not get(0)", body=function( currentSpec ) {
				var arr = new LDEV1529.ArrayListChild();
				expect( arr.get( 0 ) ).toBe( "seed" );
				expect( arr[ 1 ] ?: "no-member" ).toBe( "no-member" );
			} );

			it( title="the implements attribute accepts the java: prefix", body=function( currentSpec ) {
				var p = new LDEV1529.PrefixImplementsChild();
				expect( isInstanceOf( p, "java.util.RandomAccess" ) ).toBeTrue();
			} );

			it( title="an abstract interface method inherited from the base's superclass is served java-side", body=function( currentSpec ) {
				var c = new LDEV1529.InheritedIfaceChild();
				expect( c.callGo() ).toBe( "cfc-go" );
			} );


			it( title="base dispatch and null args work under full null support", body=function( currentSpec ) {
				var r = withFns( function() {
					var arr = new LDEV1529.ArrayListChild();
					arr.add( nullValue() );
					return { size: arr.size(), last: arr.get( 1 ), myMethod: arr.myMethod() };
				} );
				expect( r.size ).toBe( 2 );
				expect( isNull( r.last ) ).toBeTrue();
				expect( r.myMethod ).toBe( "cfml-side:default" );
			} );


			it( title="a CFML throw(object=IOException) reaches the java caller's catch clause", body=function( currentSpec ) {
				expect( new LDEV1529.LoaderChild().load( "x" ) ).toBe( "recovered: disk gone" );
			} );

			it( title="a CFML throw(cause=IOException) unwraps to the declared IOException", body=function( currentSpec ) {
				expect( new LDEV1529.CauseThrowChild().load( "x" ) ).toBe( "recovered: cause disk gone" );
			} );

			it( title="a CFML throw(type=java.io.IOException) unwraps when the method declares IOException", body=function( currentSpec ) {
				expect( new LDEV1529.TypeThrowChild().load( "x" ) ).toBe( "recovered: type boom" );
			} );

			it( title="an undeclared CFML throw surfaces as UndeclaredThrowableException naming the source", body=function( currentSpec ) {
				var r = new LDEV1529.LoaderChild().callRaw( "x" );
				expect( r ).toInclude( "UndeclaredThrowableException" );
				expect( r ).toInclude( "raw" );
				expect( r ).toInclude( "Application" );
			} );

			it( title="a broad declared Exception passes a CFML throw straight to the java caller", body=function( currentSpec ) {
				var out = new LDEV1529.BroadThrowChild().callWide();
				expect( out ).toInclude( "lucee.runtime.exp.CustomTypeException" );
				expect( out ).toInclude( "wide boom" );
				expect( findNoCase( "UndeclaredThrowableException", out ) ).toBe( 0 );
				expect( findNoCase( "PageRuntimeException", out ) ).toBe( 0 );
			} );

			it( title="a narrow declared IOException still rejects a CFML label as UndeclaredThrowableException", body=function( currentSpec ) {
				var msg = "";
				try {
					new LDEV1529.BroadThrowChild().load( "x" );
				}
				catch ( any e ) {
					msg = ( e.type ?: "" ) & ": " & ( e.message ?: "" );
				}
				expect( msg ).toInclude( "UndeclaredThrowableException" );
				expect( msg ).toInclude( "java.io.IOException" );
				expect( msg ).toInclude( "narrow boom" );
			} );

			it( title="an interface method's declared throws unwraps too (implementsJava delegate)", body=function( currentSpec ) {
				var p = createDynamicProxy( new LDEV1529.CloseableChild(), [ "java.io.Closeable" ] );
				var type = "";
				try {
					p.close();
				}
				catch ( any e ) {
					type = e.type ?: "";
				}
				expect( type ).toBe( "java.io.IOException" );
			} );


		} );

		describe( "LDEV-1529 A4: this binding and java surface", function() {

			it( title="return this from a CFML method keeps is-a", body=function( currentSpec ) {
				var impl = new LDEV1529.PureImplChild();
				expect( isInstanceOf( impl.getSelf(), "lucee.test.ldev1529.CallbackBase" ) ).toBeTrue();
			} );

			it( title="this inside a CFML method is the object the caller holds", body=function( currentSpec ) {
				var impl = new LDEV1529.PureImplChild();
				expect( impl.sameAsCaller( impl ) ).toBeTrue();
			} );

			it( title="this-scoped interface and CFML-only calls keep working", body=function( currentSpec ) {
				var impl = new LDEV1529.IdentChild();
				expect( impl.callIfSecret() ).toBe( "s3cret" );
				expect( impl.callHelper() ).toBe( "helper-ok" );
			} );

			it( title="public and protected surface from outside", body=function( currentSpec ) {
				var acc = new LDEV1529.AccessChild( "tok" );
				expect( acc.publicMethod() ).toBe( "pub:tok" );
				expect( acc.protectedMethod() ).toBe( "prot:tok" );
			} );

			it( title="super and this protected from CFML", body=function( currentSpec ) {
				var acc = new LDEV1529.AccessChild( "tok" );
			expect( acc.callThisProt() ).toBe( "prot:tok" );
			var msg = "";
			try {
				acc.callSuperProt();
			}
			catch ( any e ) {
				msg = e.message;
			}
			expect( findNoCase( "super", msg ) > 0 ).toBeTrue();
			expect( findNoCase( "AccessBase", msg ) > 0 ).toBeTrue();
			} );

			it( title="package-private does not surface", body=function( currentSpec ) {
				var acc = new LDEV1529.AccessChild( "tok" );
				var msg = "";
				try {
					acc.packageMethod();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "packageMethod", msg ) > 0 ).toBeTrue();
				expect( findNoCase( "IllegalAccess", msg ) ).toBe( 0 );
			} );



			describe( "LDEV-1529 A7: abstract stubs and default inheritance", function() {

				it( title="an unimplemented abstract base method routes to onMissingMethod, not a crash", body=function( currentSpec ) {
					var msg = "";
					try {
						var c = new LDEV1529.AbstractChild();
						msg = c.doWork();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( findNoCase( "caught-by-net", msg ) > 0 ).toBeTrue();
				} );

				it( title="a base template calling an unimplemented abstract method reaches the net java-side", body=function( currentSpec ) {
					var c = new LDEV1529.AbstractChild();
					expect( c.run() ).toBe( "caught-by-net:doWork" );
				} );

				it( title="an unimplemented protected abstract method routes to the net from a base template", body=function( currentSpec ) {
					var c = new LDEV1529.LoaderNetChild();
					expect( c.load( "k" ) ).toBe( "net:read" );
					expect( c.callRaw( "k" ) ).toBe( "net:raw" );
				} );

				it( title="an unimplemented abstract base method with no net fails as the CFML miss, not AME", body=function( currentSpec ) {
					var msg = "";
					try {
						new LDEV1529.AbstractNoNetChild().run();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( findNoCase( "AbstractMethodError", msg ) ).toBe( 0 );
					expect( findNoCase( "doWork", msg ) > 0 ).toBeTrue();
				} );

				it( title="a package-private abstract base method fails loud at wrapper creation", body=function( currentSpec ) {
					var msg = "";
					try {
						new LDEV1529.PkgAbstractChild();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( msg ).toInclude( "package-private abstract method" );
					expect( msg ).toInclude( "secret/0" );
				} );

				it( title="an unimplemented default interface method inherits the default", body=function( currentSpec ) {
					var g = new LDEV1529.GreeterChild();
					expect( g.wave() ).toBe( "wave-default" );
				} );

			} );

			describe( "LDEV-1529 C4: explicit extendsJava and bare FQN message", function() {

				it( title="extendsJava binds the java base like extends=java:", body=function( currentSpec ) {
					var arr = new LDEV1529.ExtendsJavaChild();
					arr.add( "one" );
					expect( arr.size() ).toBe( 1 );
					expect( arr.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
					expect( isInstanceOf( arr, "java.util.ArrayList" ) ).toBeTrue();
					var same = new LDEV1529.ExtendsJavaAliasChild();
					same.add( "two" );
					expect( same.size() ).toBe( 1 );
				} );

				it( title="extendsJava keeps introspection and load errors on the effective base", body=function( currentSpec ) {
					var arr = new LDEV1529.ExtendsJavaChild();
					expect( arr.getClass().getMethod( "getBaseAbsName", [] ).invoke( arr, [] ) ).toBe( "java:java.util.ArrayList" );
					expect( arr.getClass().getMethod( "getExtends", [] ).invoke( arr, [] ) ).toBe( "java:java.util.ArrayList" );
					var msg = "";
					try {
						new LDEV1529.ExtendsJavaPrivateChild();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( msg ).toInclude( "extends=[java:lucee.test.ldev1529.PrivateBase]" );
				} );

				it( title="getMetaData names the java base for both extends and extendsJava", body=function( currentSpec ) {
					expect( getMetaData( new LDEV1529.ArrayListChild() ).extends ).toBe( "java:java.util.ArrayList" );
					expect( getMetaData( new LDEV1529.ExtendsJavaChild() ).extends ).toBe( "java:java.util.ArrayList" );
				} );

				it( title="conflicting java bases fail loud", body=function( currentSpec ) {
					var msg = "";
					try {
						new LDEV1529.ExtendsJavaConflictChild();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( msg ).toInclude( "conflicting java bases" );
					expect( msg ).toInclude( "java.util.LinkedList" );
				} );

				it( title="a CFML base and extendsJava cannot be combined", body=function( currentSpec ) {
					var msg = "";
					try {
						new LDEV1529.ExtendsJavaCfcConflictChild();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( msg ).toInclude( "cannot extend both" );
					expect( msg ).toInclude( "ArrayListChild" );
				} );

				it( title="a bare Java FQN in extends gets the java: / extendsJava hint", body=function( currentSpec ) {
					var msg = "";
					try {
						new LDEV1529.BareFqnExtendsChild();
					}
					catch ( any e ) {
						msg = e.message;
					}
					expect( msg ).toInclude( "java.util.AbstractList" );
					expect( msg ).toInclude( 'extends="java:java.util.AbstractList"' );
					expect( msg ).toInclude( 'extendsJava="java.util.AbstractList"' );
				} );

			} );

		} );
	}

	function afterAll() {
		application action="update" nullSupport=false;
	}

	private any function withFns( required function body ) {
		application action="update" nullSupport=true;
		try {
			return arguments.body();
		}
		finally {
			application action="update" nullSupport=false;
		}
	}

}
