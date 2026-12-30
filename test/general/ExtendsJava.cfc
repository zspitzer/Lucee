component extends="org.lucee.cfml.test.LuceeTestCase" {

	/*
	 * Bedrock for CFML components extending or implementing Java types.
	 *
	 * Pins the generated subclass wrapper: is-a java base, strict super-ctor
	 * fit, cfml-first override with base-first fallback, public+protected
	 * visibility, java statics via ::, full-fidelity serialization on both
	 * channels, declared-throw unwrapping, and introspection of the effective
	 * java base. LDEV-1529 regression shapes are folded into these groups.
	 */
	function run( testResults, testBox ) {

		describe( "declaring the base: syntax, resolution and introspection", function() {

			it( title="1. new returns a wrapper that is-a the java base", body=function() {
				var arr = new extendsJava.ArrayListChild();
				expect( arr.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
				expect( isInstanceOf( arr, "java.util.ArrayList" ) ).toBeTrue();
				expect( isInstanceOf( arr, "java.util.List" ) ).toBeTrue();
			} );

			it( title="2. extendsJava binds the java base like extends=java:", body=function() {
				var arr = new extendsJava.ExtendsJavaChild();
				arr.add( "one" );
				expect( arr.size() ).toBe( 1 );
				expect( arr.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
				expect( isInstanceOf( arr, "java.util.ArrayList" ) ).toBeTrue();
				var same = new extendsJava.ExtendsJavaAliasChild();
				same.add( "two" );
				expect( same.size() ).toBe( 1 );
			} );

			it( title="3. the implements attribute accepts the java: prefix", body=function() {
				var p = new extendsJava.PrefixImplementsChild();
				expect( isInstanceOf( p, "java.util.RandomAccess" ) ).toBeTrue();
			} );

			it( title="4. a bare Java FQN in extends gets the java: / extendsJava hint", body=function() {
				var msg = "";
				try {
					new extendsJava.BareFqnExtendsChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "java.util.AbstractList" );
				expect( msg ).toInclude( 'extends="java:java.util.AbstractList"' );
				expect( msg ).toInclude( 'extendsJava="java.util.AbstractList"' );
			} );

			it( title="5. implementsJava interfaces are on the wrapper", body=function() {
				var arr = new extendsJava.ImplementsChild();
				expect( isInstanceOf( arr, "java.util.RandomAccess" ) ).toBeTrue();
				expect( isInstanceOf( arr, "java.util.ArrayList" ) ).toBeTrue();
			} );

			it( title="6. java interface as base fails with the implements hint", body=function() {
				var msg = "";
				try {
					new extendsJava.BadInterfaceChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "use the implements attribute", msg ) > 0 ).toBeTrue();
			} );

			it( title="6b. an unresolvable implementsJava fails loud naming the interface", body=function() {
				var msg = "";
				try {
					var x = extendsJava.BogusImplementsChild::ANY;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "lucee.test.extendsjava.NoSuchInterface" );
				expect( msg ).toInclude( "could not be loaded" );
			} );

			it( title="7. conflicting java bases fail loud", body=function() {
				var msg = "";
				try {
					new extendsJava.ExtendsJavaConflictChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "conflicting java bases" );
				expect( msg ).toInclude( "java.util.LinkedList" );
			} );

			it( title="8. a CFML base and extendsJava cannot be combined", body=function() {
				var msg = "";
				try {
					new extendsJava.ExtendsJavaCfcConflictChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "cannot extend both" );
				expect( msg ).toInclude( "ArrayListChild" );
			} );

			it( title="9. extends java.lang.Object is rejected", body=function() {
				var msg = "";
				try {
					new extendsJava.ObjectBaseChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "not a valid base", msg ) > 0 ).toBeTrue();
			} );

			it( title="10. maven-scoped javasettings resolve the base class", body=function() {
				var f = new extendsJava.MavenLiqpChild();
				expect( f.getClass().getSuperclass().getName() ).toBe( "liqp.filters.Filter" );
				expect( f.getName() ).toBe( "b" );
			} );

			it( title="11. extendsJava keeps introspection and load errors on the effective base", body=function() {
				var arr = new extendsJava.ExtendsJavaChild();
				expect( arr.getClass().getMethod( "getExtends", [] ).invoke( arr, [] ) ).toBe( "java:java.util.ArrayList" );
				var msg = "";
				try {
					new extendsJava.ExtendsJavaPrivateChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "extends=[java:lucee.test.extendsjava.PrivateBase]" );
			} );

			it( title="12. getMetaData names the java base for both extends and extendsJava", body=function() {
				expect( getMetaData( new extendsJava.ArrayListChild() ).extends ).toBe( "java:java.util.ArrayList" );
				expect( getMetaData( new extendsJava.ExtendsJavaChild() ).extends ).toBe( "java:java.util.ArrayList" );
			} );

			it( title="13. duplicate keeps the java base metadata", body=function() {
				var arr = new extendsJava.ArrayListChild();
				var dup = duplicate( arr );
				var compClass = createObject( "java", "lucee.runtime.ComponentImpl" ).getClass();
				var dm = compClass.getMethod( "getBaseAbsName", [] );
				expect( dm.invoke( dup, [] ) ).toBe( "java:java.util.ArrayList" );
				var sm = compClass.getMethod( "getJavaSuperClass", [] );
				expect( sm.invoke( dup, [] ).getName() ).toBe( "java.util.ArrayList" );
				expect( isInstanceOf( dup, "java.util.ArrayList" ) ).toBeTrue();
			} );

		} );

		describe( "construction: super constructors and strict argument fit", function() {

			it( title="1. constructor arguments reach the java super constructor", body=function() {
				var sdf = new extendsJava.SDFChild( "yyyy-MM-dd" );
				expect( sdf.toPattern() ).toBe( "yyyy-MM-dd" );
				var t = new extendsJava.ThreadChild( "worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="2. named args that cannot bind to the base ctor fail loud", body=function() {
				var msg = "";
				try {
					new extendsJava.ArrayListChild( spikeName="probe" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "constructor", msg ) > 0 ).toBeTrue();
			} );

			it( title="3. named args reach the super ctor in init's declared order", body=function() {
				var t = new extendsJava.ThreadChild( name="worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="4. named args reach the super ctor with no init — call order", body=function() {
				var t = new extendsJava.NoInitThread( name="worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="5. no init: positional args still reach the super constructor", body=function() {
				var t = new extendsJava.NoInitThread( "worker" );
				expect( t.getName() ).toBe( "worker" );
			} );

			it( title="6. a varargs-only super ctor packs the tail", body=function() {
				var v = new extendsJava.VarArgsChild( "a", "b" );
				expect( arrayLen( v.getParts() ) ).toBe( 2 );
				expect( v.getParts()[ 2 ] ).toBe( "b" );
			} );

			it( title="7. varargs super ctor selection picks the most specific component type", body=function() {
				expect( new extendsJava.VarArgsRankChild( "a", "b" ).getChosen() ).toBe( "string-varargs" );
			} );

			it( title="8. varargs super ctor selection prefers more fixed parameters on a tie", body=function() {
				expect( new extendsJava.VarArgsFixedChild( "a", "b" ).getChosen() ).toBe( "fixed+varargs:a" );
			} );

			it( title="9. strict ctor fit: exact and widening pick the base ctor, coercion rejects", body=function() {
				expect( new extendsJava.StrictChild( "x" ).getSelected() ).toBe( "string" );
				expect( new extendsJava.StrictChild( 5 ).getSelected() ).toBe( "long" );
				expect( new extendsJava.StrictChild( 5.5 ).getSelected() ).toBe( "double" );
				expect( new extendsJava.LongOnlyChild( 5 ).which() ).toBe( "long" );
				// CFML integer is a Long: it fits int by the ruling
				expect( isInstanceOf( new extendsJava.IntOnlyChild( 5 ), "lucee.test.extendsjava.IntOnlyBase" ) ).toBeTrue();
				var msg = "";
				try {
					new extendsJava.IntOnlyChild( "5" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "constructor", msg ) > 0 ).toBeTrue();
				msg = "";
				try {
					new extendsJava.FloatOnlyChild( 1.5 );
				}
				catch ( any e ) {
					msg = e.message;
				}
				// double -> float is narrowing: rejected
				expect( findNoCase( "constructor", msg ) > 0 ).toBeTrue();
			} );

			it( title="10. a base with only private ctors fails loud", body=function() {
				var msg = "";
				try {
					new extendsJava.PrivateCtorChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "no public or protected constructor", msg ) > 0 ).toBeTrue();
			} );

			it( title="11. the java-factory path is equivalent to new: loadInstance runs init", body=function() {
				var cdi = createObject( "java", "lucee.transformer.library.ClassDefinitionImpl" );
				var objClass = createObject( "java", "java.lang.Object" ).getClass();
				var clazz = cdi.cfmlToClass( "extendsJava.ArrayListChild", objClass );
				var inst = createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( clazz );
				expect( inst.myMethod() ).toBe( "cfml-side:default" );
				inst.add( "x" );
				expect( inst.size() ).toBe( 2 );
			} );

			it( title="12. createObject component path returns the wrapper too", body=function() {
				var arr = createObject( "component", "extendsJava.ArrayListChild" );
				arr.add( "one" );
				expect( arr.size() ).toBe( 1 );
				expect( arr.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
			} );

			it( title="13. init's base state is visible on the new'd wrapper", body=function() {
				var arr = new extendsJava.ArrayListChild();
				expect( arr.size() ).toBe( 1 );
			} );


			it( title="14. createObject on a base with no no-arg constructor fails loud naming the arity", body=function() {
				var msg = "";
				try {
					createObject( "component", "extendsJava.CovariantChild" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "no public or protected constructor matching 0 argument(s)" );
			} );

			it( title="15. concurrent new of a fresh java-extends CFC yields independent wrappers", body=function() {
				var threadCount = 8;
				var threadNames = [];
				for ( var t = 1; t <= threadCount; t++ ) {
					var tname = "extendsjava-new-" & t;
					arrayAppend( threadNames, tname );
					thread name="#tname#" tid=t {
						try {
							var c = new extendsJava.ConcurrentChild();
							c.add( "t" & attributes.tid );
							thread.result = "ok:" & c.getClass().getSuperclass().getName() & ":" & c.size();
						}
						catch ( any e ) {
							thread.result = "err:" & e.message;
						}
					}
				}
				thread action="join" name="#arrayToList( threadNames )#";
				for ( var tname in threadNames ) {
					var th = cfthread[ tname ];
					if ( th.status != "COMPLETED" ) throw( object=th.error );
					expect( th.result ).toBe( "ok:java.util.ArrayList:1" );
					structDelete( cfthread, tname );
				}
			} );

		} );

		describe( "dispatch: CFML-first overrides, base-first fallback and identity", function() {

			it( title="1. java base methods dispatch from CFML", body=function() {
				var arr = new extendsJava.ArrayListChild();
				arr.add( "one" );
				arr.add( "two" );
				expect( arr.size() ).toBe( 3 );
				expect( arr.get( 0 ) ).toBe( "seed" );
			} );

			it( title="2. CFML methods and state live on the component side", body=function() {
				var arr = new extendsJava.ArrayListChild();
				expect( arr.myMethod() ).toBe( "cfml-side:default" );
				expect( arr.callerMethod() ).toBe( "via:42:default" );
				arr.spikeName = "mutated";
				expect( arr.spikeName ).toBe( "mutated" );
			} );

			it( title="3. named arguments reach CFML functions on the wrapper", body=function() {
				var arr = new extendsJava.ArrayListChild();
				expect( arr.cfmlOnly( n=4 ) ).toBe( 8 );
			} );

			it( title="4. component castable delegates to the inner component", body=function() {
				var arr = new extendsJava.ArrayListChild();
				expect( toString( arr ) ).toBe( "same" );
			} );

			it( title="5. a CFC size() override serves the base's abstract int size() java-side", body=function() {
				var l = new extendsJava.AbstractListChild();
				expect( l.size() ).toBe( 3 );
				expect( l.getClass().getMethod( "size", [] ).invoke( l, [] ) ).toBe( 3 );
				expect( l.toString() ).toBe( "[item-0, item-1, item-2]" );
			} );

			it( title="6. stringification needs a String-typed _toString: base toString, missing and any-typed are loud", body=function() {
				var list = new extendsJava.PlainChild();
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
				var anyChild = new extendsJava.AnyToStringChild();
				msg = "";
				try {
					toString( anyChild );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "Can't cast Component [AnyToStringChild] to String" );
				var same1 = new extendsJava.ArrayListChild();
				var same2 = new extendsJava.ArrayListChild();
				expect( same1 == same2 ).toBeTrue();
			} );

			it( title="7. unqualified base calls resolve positionally; named-arg unqualified base calls fail loud", body=function() {
				var c = new extendsJava.UnqualifiedBaseChild();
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

			it( title="8. named args reach onMissingMethod", body=function() {
				var c = new extendsJava.NamedNetChild();
				expect( c.nosuch( foo="bar", baz="qux" ) ).toBe( "caught-by-net:nosuch:baz,foo" );
			} );

			it( title="9. dispatch-not-found error names the java base and the arity tried", body=function() {
				var p = new extendsJava.PlainChild();
				var msg = "";
				try {
					p.nosuch();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "Component [extendsJava.PlainChild] has no public function with name [nosuch] with 0 argument(s)" );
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

			it( title="10. getClass keeps its fallback when an onMissingMethod net exists", body=function() {
				var c = new extendsJava.NetChild();
				expect( c.getClass().getSuperclass().getName() ).toBe( "java.util.ArrayList" );
				expect( findNoCase( "caught-by-net", c.getClass().getName() ) ).toBe( 0 );
				expect( c.nosuch() ).toBe( "caught-by-net:nosuch" );
			} );

			it( title="11. base dispatch and null args work under full null support", body=function() {
				var r = withFns( function() {
					var arr = new extendsJava.ArrayListChild();
					arr.add( nullValue() );
					return { size: arr.size(), last: arr.get( 1 ), myMethod: arr.myMethod() };
				} );
				expect( r.size ).toBe( 2 );
				expect( isNull( r.last ) ).toBeTrue();
				expect( r.myMethod ).toBe( "cfml-side:default" );
			} );

			it( title="12. arr[1] stays a member get, not get(0)", body=function() {
				var arr = new extendsJava.ArrayListChild();
				expect( arr.get( 0 ) ).toBe( "seed" );
				expect( arr[ 1 ] ?: "no-member" ).toBe( "no-member" );
			} );

			it( title="13. return this from a CFML method keeps is-a", body=function() {
				var impl = new extendsJava.PureImplChild();
				expect( isInstanceOf( impl.getSelf(), "lucee.test.extendsjava.CallbackBase" ) ).toBeTrue();
			} );

			it( title="14. this inside a CFML method is the object the caller holds", body=function() {
				var impl = new extendsJava.PureImplChild();
				expect( impl.sameAsCaller( impl ) ).toBeTrue();
			} );

			it( title="15. this-scoped interface and CFML-only calls keep working", body=function() {
				var impl = new extendsJava.IdentChild();
				expect( impl.callIfSecret() ).toBe( "s3cret" );
				expect( impl.callHelper() ).toBe( "helper-ok" );
			} );


			it( title="16. boolean and numeric base params accept CFML-friendly values", body=function() {
				var c = new extendsJava.DispatchChild();
				expect( c.setFlag( true ) ).toBe( "flag:true" );
				expect( c.setFlag( false ) ).toBe( "flag:false" );
				expect( c.setFlag( 1 ) ).toBe( "flag:true" );
				expect( c.setFlag( "true" ) ).toBe( "flag:true" );
				expect( c.setCount( 3 ) ).toBe( "count:3" );
				expect( c.setCount( "7" ) ).toBe( "count:7" );
			} );

			it( title="17. a non-boolean argument fails loud instead of becoming false", body=function() {
				var c = new extendsJava.DispatchChild();
				var msg = "";
				try {
					c.setFlag( "maybe" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg.length() > 0 ).toBeTrue();
				msg = "";
				try {
					c.setFlag( {} );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg.length() > 0 ).toBeTrue();
				expect( c.getLast() ).toBe( "none" );
			} );

			it( title="18. a non-numeric argument fails loud instead of becoming 0", body=function() {
				var c = new extendsJava.DispatchChild();
				var msg = "";
				try {
					c.setCount( "abc" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg.length() > 0 ).toBeTrue();
				expect( c.getLast() ).toBe( "none" );
			} );


			it( title="19. a CFC implementing a java interface is accepted as a base method argument", body=function() {
				var c = new extendsJava.DispatchChild();
				var impl = new extendsJava.PureImplChild();
				expect( c.useCallback( impl ) ).toBe( "cb:s3cret" );
			} );

		} );

		describe( "implementing Java contracts: declared signatures, defaults and abstract stubs", function() {

			it( title="1. a CFML member serving an interface contract keeps the declared signature", body=function() {
				var c = new extendsJava.CmpChild();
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

			it( title="2. a CFC extending a java base serves the base's interface abstract with typed params", body=function() {
				var e = new extendsJava.AiEngineChild();
				// 0-arg getters erase alike on params, so CFML-side works either way; the declared
				// return is the java-side case — the next test
				expect( arrayLen( e.getModels() ) ).toBe( 0 );
				// the base's final 1-arg createSession calls the 6-arg abstract; the CFC's 6-arg is
				// bridged with the declared signature and serves it, so no AbstractMethodError
				expect( isNull( e.createSession( "hi" ) ) ).toBeTrue();
			} );

			it( title="3. a 0-arg interface abstract the CFC serves is callable java-side (base template method)", body=function() {
				var e = new extendsJava.AiEngineChild();
				// The base's getModels(List) template calls getModels() — a java-side invoke on the
				// wrapper. The CFC's 0-arg getModels must carry the declared List return: the cfml-first
				// loose Object bridge would claim the slot and dedupe the declared delegate away, leaving
				// the abstract open -> AbstractMethodError. Returns the CFC's [] (not the sentinel), so
				// the template routed to the CFC's getModels().
				var result = e.getModels( [ "sentinel" ] );
				expect( arrayLen( result ) ).toBe( 0 );
			} );

			it( title="4. an abstract interface method inherited from the base's superclass is served java-side", body=function() {
				var c = new extendsJava.InheritedIfaceChild();
				expect( c.callGo() ).toBe( "cfc-go" );
			} );

			it( title="5. a CFML function overrides a default interface method java-side", body=function() {
				var g = new extendsJava.GreeterOverrideChild();
				// the java-side invokeinterface: waveTwice's default body calls Greeter.wave()
				// on the proxy, so the CFC override must own the slot the JVM dispatches to
				expect( g.waveTwice() ).toBe( "cfc-wave+cfc-wave" );
			} );

			it( title="6. a default method from the java base's interfaces resolves from CFML", body=function() {
				var l = new extendsJava.AbstractListChild();
				expect( isInstanceOf( l.spliterator(), "java.util.Spliterator" ) ).toBeTrue();
			} );

			it( title="7. an unimplemented default interface method inherits the default", body=function() {
				var g = new extendsJava.GreeterChild();
				expect( g.wave() ).toBe( "wave-default" );
			} );

			it( title="8. an unimplemented abstract base method routes to onMissingMethod, not a crash", body=function() {
				var msg = "";
				try {
					var c = new extendsJava.AbstractChild();
					msg = c.doWork();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "caught-by-net", msg ) > 0 ).toBeTrue();
			} );

			it( title="9. unimplemented abstract base methods reach the net from a base template", body=function() {
				var c = new extendsJava.AbstractChild();
				expect( c.run() ).toBe( "caught-by-net:doWork" );
				var l = new extendsJava.LoaderNetChild();
				expect( l.load( "k" ) ).toBe( "net:read" );
				expect( l.callRaw( "k" ) ).toBe( "net:raw" );
			} );

			it( title="10. an unimplemented abstract base method with no net fails as the CFML miss, not AME", body=function() {
				var msg = "";
				try {
					new extendsJava.AbstractNoNetChild().run();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "AbstractMethodError", msg ) ).toBe( 0 );
				expect( findNoCase( "doWork", msg ) > 0 ).toBeTrue();
			} );

			it( title="11. a CFML override returning this serves a base's covariant return java-side", body=function() {
				var c = new extendsJava.CovariantChild( "tag" );
				var copy = c.callCopy();
				expect( isInstanceOf( copy, "lucee.test.extendsjava.CovariantBase" ) ).toBeTrue();
				expect( copy.getLabel() ).toBe( "tag" );
				expect( copy.isSame( c ) ).toBeTrue();
			} );

			it( title="12. a CFML member serving a covariant abstract base method keeps the source slot", body=function() {
				var c = new extendsJava.CovariantAbstractChild();
				expect( c.callGet() ).toBe( "cfc-get" );
				expect( c.get() ).toBe( "cfc-get" );
			} );

			it( title="13. a protected base method with wide primitive params generates a verifiable bridge", body=function() {
				var w = new extendsJava.WideChild();
				expect( w.callDescribe() ).toBe( "1:2.5:x" );
				// exercise the generated protected bridge itself
				var longClass = createObject( "java", "java.lang.Long" ).TYPE;
				var doubleClass = createObject( "java", "java.lang.Double" ).TYPE;
				var objClass = createObject( "java", "java.lang.Object" ).getClass();
				var m = w.getClass().getMethod( "describe", [ longClass, doubleClass, objClass ] );
				expect( m.invoke( w, [ 1, 2.5, "x" ] ) ).toBe( "1:2.5:x" );
			} );

		} );

		describe( "visibility and surface", function() {

			it( title="1. public and protected surface from outside", body=function() {
				var acc = new extendsJava.AccessChild( "tok" );
				expect( acc.publicMethod() ).toBe( "pub:tok" );
				expect( acc.protectedMethod() ).toBe( "prot:tok" );
			} );

			it( title="2. super and this reach a protected base method", body=function() {
				var acc = new extendsJava.AccessChild( "tok" );
				expect( acc.callThisProt() ).toBe( "prot:tok" );
				expect( acc.callSuperProt() ).toBe( "prot:tok" );
			} );

			it( title="3. package-private does not surface", body=function() {
				var acc = new extendsJava.AccessChild( "tok" );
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

			it( title="4. a protected final base method does not break class generation", body=function() {
				var child = new extendsJava.ProtectedFinalChild();
				// protected non-final hook: bridged, and the CFML-first override wins
				expect( child.callOpen() ).toBe( "open-cfml" );
				// protected final: not bridged (cannot override final), but callable — base dispatch runs the real java method
				expect( child.callFinal() ).toBe( "final-ok" );
			} );

			it( title="5. overriding a public final base method fails loud at load", body=function() {
				var msg = "";
				try {
					new extendsJava.FinalCollisionChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( findNoCase( "final method", msg ) > 0 ).toBeTrue();
				expect( findNoCase( "ping", msg ) > 0 ).toBeTrue();
			} );

			it( title="6. a package-private abstract base method fails loud at wrapper creation", body=function() {
				var msg = "";
				try {
					new extendsJava.PkgAbstractChild();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "package-private abstract method" );
				expect( msg ).toInclude( "secret/0" );
			} );

		} );

		describe( "Java statics via ::", function() {

			it( title="1. resolve CFML statics first, then java base fields", body=function() {
				expect( extendsJava.StaticChild::LIMIT ).toBe( 10 );
				expect( extendsJava.StaticChild::OPEN ).toBe( "cfml-open" );
				expect( extendsJava.StaticChild::WRITABLE ).toBe( "writable" );
				expect( extendsJava.StaticChild::PROTECTED_CONST ).toBe( "prot-const" );
				var name = "WRITABLE";
				expect( extendsJava.StaticChild::[ name ] ).toBe( "writable" );
			} );

			it( title="2. expose public and protected only, miss names the java base", body=function() {
				var msg = "";
				try {
					var p = extendsJava.StaticChild::PKG;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[PKG]" );
				msg = "";
				try {
					var h = extendsJava.StaticChild::HIDDEN;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[HIDDEN]" );
				msg = "";
				try {
					var n = extendsJava.StaticChild::NOSUCH;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "the Java base [lucee.test.extendsjava.StaticBase] cannot serve it either" );
			} );

			it( title="3. resolve java static getters, methods, and interface statics", body=function() {
				expect( extendsJava.StaticChild::DEFAULT ).toBe( "getter-default" );
				expect( toString( extendsJava.StaticChild::parse( "42" ) ) ).toBe( "42" );
				expect( extendsJava.StaticChild::protCall() ).toBe( "prot-call" );
				expect( extendsJava.StaticChild::clash() ).toBe( "cfml-clash" );
				expect( extendsJava.StaticChild::hello() ).toBe( "iface-hello" );
				expect( extendsJava.StaticChild::TIMEOUT ).toBe( "30s" );
			} );

			it( title="4. skip class, instance fields and instance methods", body=function() {
				var msg = "";
				try {
					var c = extendsJava.StaticChild::class;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[class]" );
				msg = "";
				try {
					var f = extendsJava.StaticChild::instField;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[instField]" );
				msg = "";
				try {
					var m = extendsJava.StaticChild::instanceOnly();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "[instanceOnly]" );
			} );

			it( title="5. resolve implementsJava interface fields and methods", body=function() {
				expect( extendsJava.StaticIfaceChild::TIMEOUT ).toBe( "30s" );
				expect( extendsJava.StaticIfaceChild::hello() ).toBe( "iface-hello" );
			} );

			it( title="6. fall back through a CFML base to its java base", body=function() {
				expect( extendsJava.StaticGrandChild::LIMIT ).toBe( 10 );
				expect( extendsJava.StaticGrandChild::WRITABLE ).toBe( "writable" );
				expect( extendsJava.StaticGrandChild::parse( "7" ) == 7 ).toBeTrue();
			} );

			it( title="7. java statics are read-only through ::", body=function() {
				var msg = "";
				try {
					extendsJava.StaticChild::WRITABLE = "changed";
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "WRITABLE" );
				expect( extendsJava.StaticChild::WRITABLE ).toBe( "writable" );
			} );

			it( title="8. named java static args fail loud when the compiled class has no parameter names", body=function() {
				var msg = "";
				try {
					extendsJava.ThreadChild::sleep( millis = 1 );
				}
				catch ( any e ) {
					msg = e.message ?: "";
				}
				expect( msg ).toInclude( "parameter names are not available" );
			} );

			it( title="9. :: struct surface exposes java static fields, not getter methods, and binds named args", body=function() {
				var scope = getComponentStaticScope( "extendsJava.StaticChild" );
				expect( structKeyExists( scope, "WRITABLE" ) ).toBeTrue();
				expect( structKeyExists( scope, "DEFAULT" ) ).toBeFalse();
				expect( structFind( scope, "WRITABLE" ) ).toBe( "writable" );
				expect( listFindNoCase( structKeyList( scope ), "WRITABLE" ) > 0 ).toBeTrue();
				expect( listFindNoCase( structKeyList( scope ), "DEFAULT" ) ).toBe( 0 );
				expect( arrayFind( structValueArray( scope ), "writable" ) > 0 ).toBeTrue();
				expect( structCount( scope ) > 0 ).toBeTrue();
				expect( extendsJava.StaticChild::sub( b=3, a=10 ) ).toBe( 7 );
			} );

			it( title="10. are not instance members", body=function() {
				var f = new extendsJava.StaticChild();
				var msg = "";
				try {
					var v = f.WRITABLE;
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg.length() > 0 ).toBeTrue();
			} );


			it( title="11. structCount matches the key list and does not double-count shadowed java fields", body=function() {
				var scope = getComponentStaticScope( "extendsJava.StaticChild" );
				expect( structCount( scope ) ).toBe( listLen( structKeyList( scope ) ) );
				expect( structKeyExists( scope, "SECRET" ) ).toBeFalse();
				expect( structFind( scope, "WRITABLE" ) ).toBe( "writable" );
			} );

		} );

		describe( "wrapper identity, conversions and equality", function() {

			it( title="1. secondary conversions return the same bound wrapper per contract", body=function() {
				var sys = createObject( "java", "java.lang.System" );
				var arr = new extendsJava.ArrayListChild();
				var r1 = createDynamicProxy( arr, [ "java.lang.Runnable" ] );
				var r2 = createDynamicProxy( arr, [ "java.lang.Runnable" ] );
				expect( sys.identityHashCode( r1 ) == sys.identityHashCode( r2 ) ).toBeTrue();
				expect( sys.identityHashCode( r1 ) == sys.identityHashCode( arr ) ).toBeFalse();
				var serial = createDynamicProxy( arr, [ "java.io.Serializable" ] );
				expect( sys.identityHashCode( serial ) == sys.identityHashCode( arr ) ).toBeTrue();
				var c = new extendsJava.CloseableChild();
				var cl1 = createDynamicProxy( c, [ "java.io.Closeable" ] );
				var cl2 = createDynamicProxy( c, [ "java.io.Closeable" ] );
				expect( sys.identityHashCode( cl1 ) == sys.identityHashCode( cl2 ) ).toBeTrue();
				var run1 = createDynamicProxy( c, [ "java.lang.Runnable" ] );
				var run2 = createDynamicProxy( c, [ "java.lang.Runnable" ] );
				expect( sys.identityHashCode( run1 ) == sys.identityHashCode( run2 ) ).toBeTrue();
				expect( sys.identityHashCode( run1 ) == sys.identityHashCode( cl1 ) ).toBeFalse();
			} );
			it( title="2. concurrent toJavaProxy creates one wrapper and binds it", body=function() {
				var pc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
				var reflector = createObject( "java", "lucee.runtime.reflection.Reflector" );
				var sys = createObject( "java", "java.lang.System" );
				var gate = createObject( "java", "java.util.concurrent.CountDownLatch" ).init( 2 );
				var inner = pc.loadComponent( "extendsJava.BarrierChild" );
				var noArgs = createObject( "java", "java.lang.reflect.Array" ).newInstance( createObject( "java", "java.lang.Object" ).getClass(), 0 );
				var barrierClass = new extendsJava.LoaderChild().getClass().getClassLoader().loadClass( "lucee.test.extendsjava.BarrierBase" );
				var setGate = barrierClass.getMethod( "setGate", [ gate.getClass() ] );
				setGate.invoke( javaCast( "null", "" ), [ gate ] );
				var start = createObject( "java", "java.util.concurrent.CountDownLatch" ).init( 2 );
				var names = [];
				for ( var t = 1; t <= 2; t++ ) {
					var tname = "extendsjava-toproxy-" & t;
					arrayAppend( names, tname );
					thread name="#tname#" target=inner latch=start noargs=noArgs {
						try {
							var tpc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
							attributes.latch.countDown();
							attributes.latch.await();
							var p = createObject( "java", "lucee.runtime.reflection.Reflector" ).toJavaProxy( tpc, attributes.target, attributes.noargs );
							thread.result = "ok:" & createObject( "java", "java.lang.System" ).identityHashCode( p );
						}
						catch ( any e ) {
							thread.result = "err:" & e.message;
						}
					}
				}
				thread action="join" name="#arrayToList( names )#";
				setGate.invoke( javaCast( "null", "" ), [ createObject( "java", "java.util.concurrent.CountDownLatch" ).init( 0 ) ] );
				var hashes = {};
				for ( var tname in names ) {
					var th = cfthread[ tname ];
					if ( left( th.result, 3 ) != "ok:" ) throw( "toJavaProxy thread failed: " & th.result );
					hashes[ mid( th.result, 4 ) ] = true;
					structDelete( cfthread, tname );
				}
				expect( structCount( hashes ) ).toBe( 1 );
				var bound = reflector.toJavaProxy( pc, inner, noArgs );
				expect( hashes.keyExists( javaCast( "string", sys.identityHashCode( bound ) ) ) ).toBeTrue();
			} );

			it( title="3. only java-extends wrappers add Serializable", body=function() {
				var serializable = createObject( "java", "java.lang.Class" ).forName( "java.io.Serializable" );
				var arr = new extendsJava.ArrayListChild();
				expect( serializable.isAssignableFrom( arr.getClass() ) ).toBeTrue();
				var plain = createDynamicProxy( new extendsJava.PureCfc(), [ "java.lang.Runnable" ] );
				expect( serializable.isAssignableFrom( plain.getClass() ) ).toBeFalse();
				var closeable = createDynamicProxy( new extendsJava.CloseableChild(), [ "java.io.Closeable" ] );
				expect( serializable.isAssignableFrom( closeable.getClass() ) ).toBeFalse();
				var explicit = createDynamicProxy( new extendsJava.PureCfc(), [ "java.io.Serializable" ] );
				expect( serializable.isAssignableFrom( explicit.getClass() ) ).toBeTrue();
			} );


			it( title="4. a targetless componentToClass ignores contract-specific extra proxies", body=function() {
				var plain = new extendsJava.PureCfc();
				createDynamicProxy( plain, [ "java.lang.Runnable" ] );
				var runnable = createObject( "java", "java.lang.Class" ).forName( "java.lang.Runnable" );
				expect( runnable.isAssignableFrom( plain.getClass() ) ).toBeFalse();
			} );

			it( title="5. equals/hashCode are inherited from the java base; only the unwrapped inner data-walks", body=function() {
				var a = new extendsJava.ArrayListChild();
				var b = new extendsJava.ArrayListChild();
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
				b.add( "y" );
				expect( a.equals( b ) ).toBeFalse();
				b.remove( b.size() - 1 );

				// the unwrapped inner ComponentImpl still uses StructSupport's CFC data-walk
				var innerA = a.getClass().getMethod( "getComponent", [] ).invoke( a, [] );
				var innerB = b.getClass().getMethod( "getComponent", [] ).invoke( b, [] );
				expect( innerA.equals( innerB ) ).toBeFalse();
			} );

		} );

		describe( "serialization and duplication", function() {

			it( title="1. java serialization round-trips the wrapper, base state and rebinds javaProxy", body=function() {
				var a = new extendsJava.ArrayListChild();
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
				var probeClass = new extendsJava.LoaderChild().getClass().getClassLoader().loadClass( "lucee.test.extendsjava.SerProbe" );
				expect( createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( probeClass ).isRebound( b ) ).toBeTrue();
			} );

			it( title="2. cfml rehydration is lossy on a java-extends wrapper: CFC scopes survive, java base state does not", body=function() {
				var a = new extendsJava.ArrayListChild();
				var md5 = createObject( "java", "lucee.runtime.type.util.ComponentUtil" ).md5( a );
				var wire = 'evaluateComponent("test.general.extendsJava.ArrayListChild","' & md5 & '",{"SPIKENAME":"left"},{"SPIKENAME":"default"})';
				var pc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
				var b = new "lucee.runtime.interpreter.CFMLExpressionInterpreter"( false ).interpret( pc, wire );
				expect( isInstanceOf( b, "java.util.ArrayList" ) ).toBeTrue();
				expect( b.spikeName ).toBe( "left" );
				expect( b.size() ).toBe( 0 );
			} );

			it( title="3. cfml serialize round-trips a java-extends wrapper via evaluateJava without losing base state", body=function() {
				var a = new extendsJava.ArrayListChild();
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
				var probeClass = new extendsJava.LoaderChild().getClass().getClassLoader().loadClass( "lucee.test.extendsjava.SerProbe" );
				expect( createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( probeClass ).isRebound( b ) ).toBeTrue();
				var g = new extendsJava.GreeterChild();
				g.greeting = "hi";
				expect( serialize( g ) ).toInclude( "evaluateComponent" );
			} );

			it( title="4. dump names the java base for both extends and extendsJava", body=function() {
				expect( dumpText( new extendsJava.ArrayListChild() ) ).toInclude( "java:java.util.ArrayList" );
				expect( dumpText( new extendsJava.ExtendsJavaChild() ) ).toInclude( "java:java.util.ArrayList" );
			} );

			it( title="5. JavaConverter.deserialize resolves the generated proxy via the RPC classloader", body=function() {
				var a = new extendsJava.ArrayListChild();
				a.add( "x" );
				a.spikeName = "left";
				var converter = createObject( "java", "lucee.runtime.converter.JavaConverter" );
				var b = converter.deserialize( converter.serialize( a ) );
				expect( isInstanceOf( b, "java.util.ArrayList" ) ).toBeTrue();
				expect( b.size() ).toBe( 2 );
				expect( b.spikeName ).toBe( "left" );
				var probeClass = new extendsJava.LoaderChild().getClass().getClassLoader().loadClass( "lucee.test.extendsjava.SerProbe" );
				expect( createObject( "java", "lucee.commons.lang.ClassUtil" ).loadInstance( probeClass ).isRebound( b ) ).toBeTrue();
			} );

			it( title="6. a non-serializable java base field fails loud", body=function() {
				var msg = "";
				try {
					serialize( new extendsJava.NonSerChild() );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "NotSerializableException" );
			} );

			it( title="7. extendsJava serializes via evaluateJava through the direct contract", body=function() {
				var a = new extendsJava.ExtendsJavaChild();
				a.add( "x" );
				var wire = serialize( a );
				expect( left( wire, 13 ) ).toBe( "evaluateJava(" );
				var pc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
				var b = new "lucee.runtime.interpreter.CFMLExpressionInterpreter"( false ).interpret( pc, wire );
				expect( isInstanceOf( b, "java.util.ArrayList" ) ).toBeTrue();
				expect( b.size() ).toBe( 1 );
			} );

		} );

		describe( "declared throws and exception unwrapping", function() {

			it( title="1. a CFML throw(object=IOException) reaches the java caller's catch clause", body=function() {
				expect( new extendsJava.LoaderChild().load( "x" ) ).toBe( "recovered: disk gone" );
			} );

			it( title="2. a CFML throw(cause=IOException) unwraps to the declared IOException", body=function() {
				expect( new extendsJava.CauseThrowChild().load( "x" ) ).toBe( "recovered: cause disk gone" );
			} );

			it( title="3. a CFML throw(type=java.io.IOException) unwraps when the method declares IOException", body=function() {
				expect( new extendsJava.TypeThrowChild().load( "x" ) ).toBe( "recovered: type boom" );
			} );

			it( title="4. an undeclared CFML throw surfaces as UndeclaredThrowableException naming the source", body=function() {
				var r = new extendsJava.LoaderChild().callRaw( "x" );
				expect( r ).toInclude( "UndeclaredThrowableException" );
				expect( r ).toInclude( "raw" );
				expect( r ).toInclude( "Application" );
			} );

			it( title="5. a broad declared Exception passes a CFML throw straight to the java caller", body=function() {
				var out = new extendsJava.BroadThrowChild().callWide();
				expect( out ).toInclude( "lucee.runtime.exp.CustomTypeException" );
				expect( out ).toInclude( "wide boom" );
				expect( findNoCase( "UndeclaredThrowableException", out ) ).toBe( 0 );
				expect( findNoCase( "PageRuntimeException", out ) ).toBe( 0 );
			} );

			it( title="6. a narrow declared IOException still rejects a CFML label as UndeclaredThrowableException", body=function() {
				var msg = "";
				try {
					new extendsJava.BroadThrowChild().load( "x" );
				}
				catch ( any e ) {
					msg = ( e.type ?: "" ) & ": " & ( e.message ?: "" );
				}
				expect( msg ).toInclude( "UndeclaredThrowableException" );
				expect( msg ).toInclude( "java.io.IOException" );
				expect( msg ).toInclude( "narrow boom" );
			} );

			it( title="7. an interface method's declared throws unwraps too (implementsJava delegate)", body=function() {
				var p = createDynamicProxy( new extendsJava.CloseableChild(), [ "java.io.Closeable" ] );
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

		describe( "super calls into the java base", function() {

			it( title="1. a CFML override reaches the shadowed Java base method without recursing", body=function() {
				var c = new extendsJava.SuperChild();
				expect( c.add( "a" ) ).toBeTrue();
				expect( c.add( "b" ) ).toBeTrue();
				expect( c.callBaseGet( 1 ) ).toBe( "a" );
				expect( c.callBaseGet( 2 ) ).toBe( "b" );
			} );

			it( title="2. an overloaded Java base method resolves by arity and argument type", body=function() {
				var c = new extendsJava.SuperChild();
				c.add( "tail" );
				expect( c.addAt( 1, "head" ) ).toBeTrue();
				expect( c.callBaseGet( 1 ) ).toBe( "head" );
				expect( c.callBaseGet( 2 ) ).toBe( "tail" );
			} );

			it( title="3. super reaches an un-shadowed Java base method", body=function() {
				var c = new extendsJava.SuperChild();
				c.add( "v" );
				expect( c.size() ).toBe( 101 );
			} );

			it( title="4. super reaches a protected base method", body=function() {
				var c = new extendsJava.SuperProtChild( "tok" );
				expect( c.callSuperProt() ).toBe( "prot:tok" );
			} );

			it( title="5. a missing super method fails loud instead of hitting onMissingMethod", body=function() {
				var c = new extendsJava.SuperChild();
				var msg = "";
				try {
					c.callMissing();
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "noSuchBaseMethod" );
			} );

			it( title="6. a CFML base super chain still works above a java-extends CFC", body=function() {
				var c = new extendsJava.SuperGrandChild();
				expect( c.add( "x" ) ).toBe( "grand" );
			} );

			it( title="7. super reaches a shadowed default interface method without recursing", body=function() {
				var c = new extendsJava.SuperGreeterChild();
				expect( c.wave() ).toBe( "super:wave-default" );
				expect( c.waveTwice() ).toBe( "super:wave-default+super:wave-default" );
			} );


			it( title="8. super does not accept named arguments", body=function() {
				var c = new extendsJava.SuperChild();
				var msg = "";
				try {
					c.addNamed( "x" );
				}
				catch ( any e ) {
					msg = e.message;
				}
				expect( msg ).toInclude( "super does not support named arguments" );
			} );


			it( title="9. super reaches a default method declared on a parent interface", body=function() {
				var c = new extendsJava.ParentWaveChild();
				expect( c.ping() ).toBe( "super:parent-default" );
			} );

			it( title="10. super reaches a default method declared on the java base's interface", body=function() {
				var l = new extendsJava.SuperListChild();
				expect( isInstanceOf( l.spliterator(), "java.util.Spliterator" ) ).toBeTrue();
			} );

		} );
	}


	function afterAll() {
		application action="update" nullSupport=false;
	}

	private string function dumpText( required any value ) {
		var pc = createObject( "java", "lucee.runtime.engine.ThreadLocalPageContext" ).get();
		var empty = createObject( "java", "java.util.HashSet" ).init();
		var props = createObject( "java", "lucee.runtime.dump.DumpProperties" ).init( 1, empty, empty, 0, false, false );
		var table = createObject( "java", "lucee.runtime.dump.DumpUtil" ).toDumpData( arguments.value, pc, 1, props );
		var text = "";
		for ( var row in table.getRows() ) {
			for ( var item in row.getItems() ) text &= item.toString() & " ";
		}
		return text;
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