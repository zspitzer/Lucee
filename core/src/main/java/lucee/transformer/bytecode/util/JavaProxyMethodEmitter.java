package lucee.transformer.bytecode.util;

import static lucee.transformer.bytecode.util.JavaProxyFactory.*;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;

import lucee.runtime.Component;
import lucee.runtime.ComponentImpl;
import lucee.runtime.config.ConfigWeb;
import lucee.runtime.java.ComponentProxy;
import lucee.runtime.java.JavaSuperUtil;
import lucee.runtime.java.JavaProxy;
import lucee.runtime.op.JavaProxyUtilImpl;
import lucee.runtime.reflection.Reflector;
import lucee.runtime.type.FunctionArgument;
import lucee.runtime.type.KeyImpl;
import lucee.runtime.component.Member;
import lucee.runtime.type.UDF;
import lucee.transformer.bytecode.visitor.ArrayVisitor;

final class JavaProxyMethodEmitter {

	private static final short TYPE_CFC = 1;
	private static final short TYPE_UDF = 2;
	private static final Type COMPONENT_TYPE = Type.getType(Component.class);
	private static final Type CONFIG_TYPE = Type.getType(ConfigWeb.class);

	static void emitUdfMethods(ClassWriter cw, Set<Class> cDone, Map<String, Class> mDone, UDF udf, Class interf, String className) throws IOException {
		_createProxy(cw, cDone, mDone, udf, interf, className);
	}

	static void emitComponentMethods(ClassWriter cw, Set<Class> cDone, Map<String, Class> mDone, Component cfc, Class extendz, Class[] interfaces, ClassLoader cl,
			String className) throws IOException {
		boolean javaSuper = cfc instanceof ComponentImpl && ((ComponentImpl) cfc).getJavaSuperClass() != null;
		// cfml-first only for java-extends wrappers: bridge the CFC's own members before the
		// interface delegates so a CFC function named after a base/Component method wins
		if (javaSuper) createProxyFromComponentInterface(cl, cw, cDone, mDone, cfc, className, interfaces);
		// extends-java: the base's own interfaces carry abstract methods the CFC serves by
		// name. Walk them too so a declared-signature delegate overrides them - else the
		// inherited abstract stays unimplemented and the base's template-method call
		// (AIEngineSupport.createSession calls the 6-arg) hits AbstractMethodError at invoke.
		// Before the CFC interfaces: the Component protocol loop would otherwise claim a
		// shared slot (AbstractList size() -> ComponentImpl.size()) ahead of the base contract.
		if (javaSuper) for (Class<?> iface: getBaseInterfaces(extendz)) {
			_createProxy(cw, cDone, mDone, cfc, iface, className);
		}

		// abstract methods declared on the base class hierarchy need a concrete slot too:
		// a CFML-side net is unreachable from Java until the proxy overrides the method
		if (javaSuper) createAbstractBaseStubs(cw, mDone, extendz, className);
		for (int i = 0; i < interfaces.length; i++) {
			_createProxy(cw, cDone, mDone, cfc, interfaces[i], className);
		}
		if (!javaSuper) createProxyFromComponentInterface(cl, cw, cDone, mDone, cfc, className, interfaces);

		// protected base methods get a public super-bridge: the generated proxy is a subclass,
		// so widening is legal bytecode and CFML's public-only member lookup can see them;
		// a CFC override already won via the cfml-first bridge (mDone)
		if (cfc instanceof ComponentImpl && ((ComponentImpl) cfc).hasJavaContract()) createSuperBridges(cw, mDone, cfc, extendz, cl, interfaces);
		if (extendz != Object.class) createProtectedSuperBridges(cw, mDone, extendz, className);
	}

	private static final class MethodDef {
		final Class<?>[] classArgs;
		final Class<?> classRtn;
		final Type[] typeArgs;
		final Type typeRtn;
		final org.objectweb.asm.commons.Method method;
		final GeneratorAdapter adapter;

		MethodDef(Class<?>[] classArgs, Class<?> classRtn, Type[] typeArgs, Type typeRtn, org.objectweb.asm.commons.Method method, GeneratorAdapter adapter) {
			this.classArgs = classArgs;
			this.classRtn = classRtn;
			this.typeArgs = typeArgs;
			this.typeRtn = typeRtn;
			this.method = method;
			this.adapter = adapter;
		}
	}

	private static MethodDef beginMethod(ClassWriter cw, Map<String, Class> mDone, SimpleMethod src, String className, int access) throws IOException {
		final Class<?>[] classArgs = src.getParameterClasses(Object.class);
		final Class<?> classRtn = src.getReturnClass(Object.class);
		String str = methodKey(src.getName(), classArgs, classRtn);
		if (mDone.get(str) != null) return null;
		mDone.put(str, classRtn);
		Type[] typeArgs = ASMUtil.toTypes(classArgs);
		Type typeRtn = Type.getType(classRtn);
		org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method(src.getName(), typeRtn, typeArgs);
		GeneratorAdapter adapter = new GeneratorAdapter(access, method, null, null, cw);
		return new MethodDef(classArgs, classRtn, typeArgs, typeRtn, method, adapter);
	}

	private static void _createMethodDirect(ClassWriter cw, Map<String, Class> mDone, SimpleMethod src, String className) throws IOException {
		MethodDef def = beginMethod(cw, mDone, src, className, Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL);
		if (def == null) return;
		GeneratorAdapter adapter = def.adapter;
		adapter.loadThis();
		adapter.getField(Type.getObjectType(className), "cfc", COMPONENT_TYPE);
		for (int a = 0; a < def.typeArgs.length; a++) adapter.loadArg(a);
		adapter.invokeInterface(COMPONENT_TYPE, def.method);
		adapter.returnValue();
		adapter.endMethod();
	}

	private static void _createMethodJavaSuper(ClassWriter cw, Map<String, Class> mDone, SimpleMethod src, String className, int variant) throws IOException {
		MethodDef def = beginMethod(cw, mDone, src, className, Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL);
		if (def == null) return;
		GeneratorAdapter adapter = def.adapter;
		Type owner = Type.getObjectType(className);
		// Objects.call(PageContext,Key,Object[]) and Component.call(PageContext,String,Object[]) are the
		// 3-param shapes (variant 2/1); Component.call(PageContext,int,Key,Object[]) is the 4-param one
		if (variant > 0) {
			adapter.loadArg(0);
			adapter.loadThis();
			adapter.getField(owner, "cfc", COMPONENT_TYPE);
			adapter.loadThis();
			adapter.loadArg(1);
			adapter.loadArg(2);
			adapter.invokeStatic(JAVA_SUPER_UTIL, variant == 1 ? JAVA_SUPER_UTIL_CALL_STR : JAVA_SUPER_UTIL_CALL_KEY);
		}
		else {
			adapter.loadArg(0);
			adapter.loadThis();
			adapter.getField(owner, "cfc", COMPONENT_TYPE);
			adapter.loadThis();
			adapter.loadArg(2);
			adapter.loadArg(3);
			adapter.loadArg(1);
			adapter.invokeStatic(JAVA_SUPER_UTIL, JAVA_SUPER_UTIL_CALL);
		}
		adapter.returnValue();
		adapter.endMethod();
	}


	private static Class<?> getJavaSuper(Component cfc) {
		Component c = cfc instanceof ComponentProxy ? ((ComponentProxy) cfc).getComponent() : cfc;
		return c instanceof ComponentImpl ? ((ComponentImpl) c).getJavaSuperClass() : null;
	}

	private static final ClassValue<List<Method>> BASE_METHODS = new ClassValue<List<Method>>() {
		@Override
		protected List<Method> computeValue(Class<?> base) {
			List<Method> list = new ArrayList<Method>();
			Class<?> clazz = base;
			while (clazz != null && clazz != Object.class) {
				for (Method m: clazz.getDeclaredMethods()) {
					int mod = m.getModifiers();
					if (Modifier.isStatic(mod)) continue;
					if (!Modifier.isPublic(mod) && !Modifier.isProtected(mod)) continue;
					String key = methodKey(m.getName(), m.getParameterTypes(), m.getReturnType());
					boolean dup = false;
					for (Method x: list) {
						if (methodKey(x.getName(), x.getParameterTypes(), x.getReturnType()).equals(key)) {
							dup = true;
							break;
						}
					}
					if (!dup) list.add(m);
				}
				clazz = clazz.getSuperclass();
			}
			return Collections.unmodifiableList(list);
		}
	};

	private static List<Method> getBaseMethods(Class<?> base) {
		return BASE_METHODS.get(base);
	}

	static List<Class<?>> superBridgeInterfaces(Component cfc, ClassLoader cl, Class[] interfaces, Class<?> base) throws IOException {
		// INVOKESPECIAL on a default method requires its declaring interface to be a direct
		// superinterface of the generated class - inherited defaults (parent interfaces, the java
		// base's interfaces) are not, so add the ones a $super$ bridge targets
		List<Class<?>> out = new ArrayList<Class<?>>();
		Component cfci = cfc instanceof ComponentProxy ? ((ComponentProxy) cfc).getComponent() : cfc;
		if (!(cfci instanceof ComponentImpl) || !((ComponentImpl) cfci).hasJavaContract()) return out;
		List<SimpleMethod> methods = ComponentImpl.getSimpleMethods(cl, (ComponentImpl) cfci, ComponentImpl.ACCESS_PRIVATE);
		if (methods == null) return out;
		Set<String> names = new HashSet<String>();
		for (SimpleMethod m: methods) names.add(m.getName().toLowerCase(Locale.ENGLISH));
		List<Method> candidates = new ArrayList<Method>();
		Set<Class<?>> seen = new HashSet<Class<?>>();
		for (Class<?> iface: interfaces) JavaSuperUtil.collectDefaultMethods(iface, candidates, seen);
		for (Class<?> iface: getBaseInterfaces(base)) JavaSuperUtil.collectDefaultMethods(iface, candidates, seen);
		Set<Class<?>> direct = new HashSet<Class<?>>();
		for (Class<?> iface: interfaces) direct.add(iface);
		for (Method m: candidates) {
			if (Modifier.isAbstract(m.getModifiers()) || isObjectMethod(m.getName())) continue;
			if (!names.contains(m.getName().toLowerCase(Locale.ENGLISH))) continue;
			Class<?> iface = m.getDeclaringClass();
			if (!iface.isInterface() || !direct.add(iface)) continue;
			out.add(iface);
		}
		return out;
	}

	private static void createSuperBridges(ClassWriter cw, Map<String, Class> mDone, Component cfc, Class<?> base, ClassLoader cl, Class[] interfaces) throws IOException {
		ComponentImpl cfci = cfc instanceof ComponentImpl ? (ComponentImpl) cfc : (ComponentImpl) ((ComponentProxy) cfc).getComponent();
		List<SimpleMethod> methods = ComponentImpl.getSimpleMethods(cl, cfci, ComponentImpl.ACCESS_PRIVATE);
		if (methods == null) return;
		Set<String> names = new HashSet<String>();
		for (SimpleMethod m: methods) names.add(m.getName().toLowerCase(Locale.ENGLISH));
		List<Method> candidates = new ArrayList<Method>(getBaseMethods(base));
		Set<Class<?>> seen = new HashSet<Class<?>>();
		for (Class<?> iface: interfaces) JavaSuperUtil.collectDefaultMethods(iface, candidates, seen);
		for (Class<?> iface: getBaseInterfaces(base)) JavaSuperUtil.collectDefaultMethods(iface, candidates, seen);
		for (Method m: candidates) {
			if (Modifier.isAbstract(m.getModifiers()) || isObjectMethod(m.getName())) continue;
			if (!names.contains(m.getName().toLowerCase(Locale.ENGLISH))) continue;
			String bridgeName = JavaSuperUtil.SUPER_BRIDGE_PREFIX + m.getName();
			String str = methodKey(bridgeName, m.getParameterTypes(), m.getReturnType());
			if (mDone.get(str) != null) continue;
			mDone.put(str, m.getReturnType());
			Type[] typeArgs = ASMUtil.toTypes(m.getParameterTypes());
			Type typeRtn = Type.getType(m.getReturnType());
			org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method(bridgeName, typeRtn, typeArgs);
			GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL, method, null, null, cw);
			adapter.loadThis();
			for (int i = 0; i < typeArgs.length; i++) adapter.loadArg(i);
			adapter.visitMethodInsn(Opcodes.INVOKESPECIAL, Type.getType(m.getDeclaringClass()).getInternalName(), m.getName(), Type.getMethodDescriptor(typeRtn, typeArgs), m.getDeclaringClass().isInterface());
			adapter.returnValue();
			adapter.endMethod();
		}
	}

	private static void createProtectedSuperBridges(ClassWriter cw, Map<String, Class> mDone, Class<?> base, String className) {
		for (Method m: getBaseMethods(base)) {
			int mod = m.getModifiers();
			if (!Modifier.isProtected(mod) || Modifier.isAbstract(mod) || Modifier.isFinal(mod)) continue;
			if (isObjectMethod(m.getName())) continue;
			String str = methodKey(m.getName(), m.getParameterTypes(), m.getReturnType());
			if (mDone.get(str) != null) continue;
			mDone.put(str, m.getReturnType());
			Type[] typeArgs = ASMUtil.toTypes(m.getParameterTypes());
			Type typeRtn = Type.getType(m.getReturnType());
			org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method(m.getName(), typeRtn, typeArgs);
			GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL, method, null, null, cw);
			adapter.loadThis();
			for (int i = 0; i < typeArgs.length; i++) {
				// loadArg tracks local slot widths (long/double take two slots)
				adapter.loadArg(i);
			}
			adapter.visitMethodInsn(Opcodes.INVOKESPECIAL, Type.getType(m.getDeclaringClass()).getInternalName(), m.getName(), Type.getMethodDescriptor(typeRtn, typeArgs), false);
			adapter.returnValue();
			adapter.endMethod();
		}
	}

	private static boolean providesJavaSuper(Component cfc, String name, Class<?>[] pts) {
		Class<?> base = getJavaSuper(cfc);
		if (base == null) return false;
		for (Method m: getBaseMethods(base)) {
			if (!m.getName().equals(name) || !Arrays.equals(m.getParameterTypes(), pts)) continue;
			if (Modifier.isAbstract(m.getModifiers())) continue;
			return true;
		}
		return false;
	}


	private static Method findBaseOverride(Component cfc, final String name, int arity) {
		Class<?> base = getJavaSuper(cfc);
		if (base == null) return null;
		List<Method> candidates = new ArrayList<Method>();
		for (Method m: getBaseMethods(base)) {
			if (m.getParameterTypes().length != arity) continue;
			if (!m.getName().equalsIgnoreCase(name)) continue;
			candidates.add(m);
		}
		if (candidates.isEmpty()) return null;
		Collections.sort(candidates, new Comparator<Method>() {
			public int compare(Method a, Method b) {
				boolean ea = a.getName().equals(name);
				boolean eb = b.getName().equals(name);
				if (ea != eb) return ea ? -1 : 1;
				boolean ba = a.isBridge();
				boolean bb = b.isBridge();
				if (ba != bb) return ba ? 1 : -1;
				boolean aa = Modifier.isAbstract(a.getModifiers());
				boolean ab = Modifier.isAbstract(b.getModifiers());
				if (aa != ab) return aa ? 1 : -1;
				if (a.isVarArgs() != b.isVarArgs()) return a.isVarArgs() ? 1 : -1;
				return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
			}
		});
		return candidates.get(0);
	}

	private static boolean isObjectMethod(String name) {
		return JavaSuperUtil.isObjectMethod(name);
	}

	private static String methodKey(String name, Class<?>[] pts) {
		return name + "(" + Reflector.getDspMethods(pts) + ")";
	}

	private static String methodKey(String name, Class<?>[] pts, Class<?> rtn) {
		return name + "(" + Reflector.getDspMethods(pts) + "):" + rtn.getName();
	}

	private static List<Class<?>> getBaseInterfaces(Class<?> base) {
		List<Class<?>> list = new ArrayList<Class<?>>();
		if (base == null) return list;
		// interfaces inherited from a superclass of the base are part of the contract too
		for (Class<?> c = base; c != null && c != Object.class; c = c.getSuperclass()) {
			for (Class<?> iface: c.getInterfaces()) {
				if (!list.contains(iface)) list.add(iface);
			}
		}
		return list;
	}
	private static void createAbstractBaseStubs(ClassWriter cw, Map<String, Class> mDone, Class<?> base, String className) throws IOException {
		Set<String> seen = new HashSet<String>();
		for (Class<?> c = base; c != null && c != Object.class; c = c.getSuperclass()) {
			for (Method m: c.getDeclaredMethods()) {
				int mod = m.getModifiers();
				if (Modifier.isStatic(mod)) continue;
				String key = methodKey(m.getName(), m.getParameterTypes()) + ":" + m.getReturnType().getName();
				if (!seen.add(key)) continue;
				if (!Modifier.isAbstract(mod)) continue;
				if (!Modifier.isPublic(mod) && !Modifier.isProtected(mod))
					throw new IOException("definition [" + base.getName() + "] has package-private abstract method [" + m.getName() + "/" + m.getParameterTypes().length
							+ "] that the component cannot override");
				_createMethod(cw, mDone, new SimpleMethodReflect(m), className, TYPE_CFC);
			}
		}
	}




	// keys the interface loop will emit: the declared signature must own the slot, so the
	// cfml-first bridge skips them. Mirrors the loop's decisions - Component protocol delegates
	// stay out of the race (a CFC member named after a protocol method wins), statics are
	// skipped, and what the java base already provides concrete is skipped too: no delegate,
	// no claim.
	private static Set<String> claimedInterfaceKeys(Component cfc, Class[] interfaces) {
		Set<String> claimed = new HashSet<String>();
		List<Class> all = new ArrayList<Class>();
		if ( interfaces != null ) Collections.addAll( all, interfaces );
		Class<?> base = getJavaSuper( cfc );
		// extends-only wrapper: the base's interfaces are part of the contract too - claim their
		// abstract slots so the cfml-first bridge yields them to the declared-signature delegate
		if ( base != null ) for ( Class<?> iface: getBaseInterfaces( base ) ) all.add( iface );
		for ( Class<?> clazz: all ) {
			if (clazz == Component.class) continue;
			for (Method m: clazz.getMethods()) {
				int mod = m.getModifiers();
				if (Modifier.isStatic(mod)) continue;
				if (providesJavaSuper(cfc, m.getName(), m.getParameterTypes())) continue;
				claimed.add(methodKey(m.getName(), m.getParameterTypes()));
			}
		}
		return claimed;
	}






	private static void _createProxy(ClassWriter cw, Set<Class> cDone, Map<String, Class> mDone, UDF udf, Class clazz, String className) throws IOException {
		if (cDone.contains(clazz)) return;

		cDone.add(clazz);

		// super class
		Class superClass = clazz.getSuperclass();
		if (superClass != null) _createProxy(cw, cDone, mDone, udf, superClass, className);

		// interfaces
		Class[] interfaces = clazz.getInterfaces();
		if (interfaces != null) for (int i = 0; i < interfaces.length; i++) {
			_createProxy(cw, cDone, mDone, udf, interfaces[i], className);
		}

		Method[] methods = clazz.getMethods();
		if (methods != null) for (int i = 0; i < methods.length; i++) {
			if (methods[i].isDefault() || Modifier.isStatic(methods[i].getModifiers())) continue;
			_createMethod(cw, mDone, new SimpleMethodReflect(methods[i]), className, TYPE_UDF);
		}
	}

	private static void createProxyFromComponentInterface(ClassLoader cl, ClassWriter cw, Set<Class> cDone, Map<String, Class> mDone, Component cfc, String className, Class[] interfaces) throws IOException {
		if (cDone.contains(cfc.getClass())) return;
		cDone.add(cfc.getClass());

		// an interface-declared signature owns its slot: the delegate satisfies the JVM contract
		// and routes to the CFML member by name, converting to the declared return type - a
		// cfml-first bridge with a different return would dedup the declared method away
		// silently (AbstractMethodError at the first java-side call)
		Set<String> claimed = claimedInterfaceKeys(cfc, interfaces);

		ComponentImpl cfci = cfc instanceof ComponentImpl ? (ComponentImpl) cfc : (ComponentImpl) ((ComponentProxy) cfc).getComponent();
		List<SimpleMethod> methods = ComponentImpl.getSimpleMethods(cl, cfci, ComponentImpl.ACCESS_PUBLIC);

		if (methods != null) {
			for (SimpleMethod m: methods) {
				String nm = m.getName();
				// cfml-first: a base method the CFC explicitly defines is bridged with the base's
				// exact signature - the loose CFML function signature can never override it
				java.lang.reflect.Method baseOverride = findBaseOverride(cfc, nm, m.getParameterClasses().length);
				if (baseOverride != null) {
					// a final base method can't be overridden - fail loud naming the collision:
					// a silent skip leaves the CFML function dead (the real java one wins,
					// Thread.getName()) and a delegate would be a VerifyError at class load
					if (Modifier.isFinal(baseOverride.getModifiers()))
						throw new IOException("definition [" + getJavaSuper(cfc).getName() + "] has final method [" + nm + "/" + m.getParameterClasses().length + "] that the component cannot override - remove or rename the CFML function");
					if (claimed.contains(methodKey(nm, baseOverride.getParameterTypes()))) continue;
					_createMethod(cw, mDone, new SimpleMethodProvided(nm, baseOverride.getParameterTypes(), baseOverride.getReturnType(), baseOverride.getExceptionTypes()), className, TYPE_CFC);
					continue;
				}
				if (claimed.contains(methodKey(nm, m.getParameterClasses(Object.class)))) continue;
				_createMethod(cw, mDone, m, className, TYPE_CFC);
			}
		}
	}

	private static boolean hasCfcMember(Component cfc, String name, int arity) {
		ComponentImpl cfci = cfc instanceof ComponentImpl ? (ComponentImpl) cfc : (ComponentImpl) ((ComponentProxy) cfc).getComponent();
		Member m = cfci.getMember(ComponentImpl.ACCESS_PUBLIC, KeyImpl.init(name), false, false);
		if (!(m instanceof UDF)) return false;
		FunctionArgument[] fa = ((UDF) m).getFunctionArguments();
		return arity <= fa.length;
	}


	private static void _createProxy(ClassWriter cw, Set<Class> cDone, Map<String, Class> mDone, Component cfc, Class clazz, String className) throws IOException {
		if (cDone.contains(clazz)) return;

		cDone.add(clazz);

		// super class
		Class superClass = clazz.getSuperclass();
		if (superClass != null) _createProxy(cw, cDone, mDone, cfc, superClass, className);

		// interfaces
		Class[] interfaces = clazz.getInterfaces();
		if (interfaces != null) for (int i = 0; i < interfaces.length; i++) {
			_createProxy(cw, cDone, mDone, cfc, interfaces[i], className);
		}

		Method[] methods = clazz.getMethods();
		if (methods == null) return;
		boolean protocol = clazz.isAssignableFrom(Component.class);
		for (int i = 0; i < methods.length; i++) {
			Method method = methods[i];
			if (Modifier.isStatic(method.getModifiers())) continue;
			// default methods are left to the JVM: the proxy does not override them, so the
			// interface default resolves on the instance - a CFC delegate here would loop back
			// through onMissingMethod (the CFC does not serve the name)
			String name = method.getName();
			Class<?>[] pts = method.getParameterTypes();
			// default methods stay with the JVM unless the CFC explicitly defines the name: an
			// unimplemented default must not be bridged (it would loop through onMissingMethod
			// back to the default), but a CFC override owns the declared slot
			if (method.isDefault() && !hasCfcMember(cfc, name, pts.length)) continue;
			if (protocol && "call".equals(name)) {
				_createMethodJavaSuper(cw, mDone, new SimpleMethodReflect(method), className, pts.length == 3 ? (pts[1] == String.class ? 1 : 2) : 0);
				continue;
			}
			if (protocol) {
				if (isObjectMethod(name)) continue;
				// when the java base already provides the concrete signature, inherit the real java
				// behaviour instead of shadowing it with a ComponentImpl delegate
				if (providesJavaSuper(cfc, name, pts)) continue;
				_createMethodDirect(cw, mDone, new SimpleMethodReflect(method), className);
				continue;
			}
			if (providesJavaSuper(cfc, name, pts)) continue;
			_createMethod(cw, mDone, new SimpleMethodReflect(method), className, TYPE_CFC);
		}
	}

	private static class SimpleMethodReflect extends SimpleMethodSupport {
		private Method method;

		public SimpleMethodReflect(Method method) {
			this.method = method;
		}

		@Override
		public String getName() {
			return method.getName();
		}

		@Override
		public Class[] getParameterClasses() {
			return method.getParameterTypes();
		}

		@Override
		public Class[] getParameterClasses(Class defaultValue) {
			return method.getParameterTypes();
		}

		@Override
		public Class getReturnClass() {
			return method.getReturnType();
		}

		@Override
		public Class getReturnClass(Class defaultValue) {
			return method.getReturnType();
		}


		@Override
		public Class[] getExceptionClasses() {
			return method.getExceptionTypes();
		}

		@Override
		public String getReturnType() {
			return method.getReturnType().getName();
		}
	}

	private static class SimpleMethodProvided extends SimpleMethodSupport {

		private String name;
		private Class[] parameterTypes;
		private Class returnType;

		private Class[] exceptionClasses;

		public SimpleMethodProvided(String name, Class[] parameterTypes, Class returnType, Class[] exceptionClasses) {
			this.name = name;
			this.parameterTypes = parameterTypes;
			this.returnType = returnType;
			this.exceptionClasses = exceptionClasses;
		}

		@Override
		public String getName() {
			return name;
		}

		@Override
		public Class[] getParameterClasses() {
			return parameterTypes;
		}

		@Override
		public Class[] getParameterClasses(Class defaultValue) {
			return parameterTypes;
		}

		@Override
		public Class getReturnClass() {
			return returnType;
		}

		@Override
		public Class getReturnClass(Class defaultValue) {
			return returnType;
		}


		@Override
		public Class[] getExceptionClasses() {
			return exceptionClasses;
		}

		@Override
		public String getReturnType() {
			return returnType.getName();
		}
	}

	private static void _createMethod(ClassWriter cw, Map<String, Class> mDone, SimpleMethod src, String className, short type) throws IOException {
		// TODO allow return type of the class itself
		MethodDef def = beginMethod(cw, mDone, src, className, Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL);
		if (def == null) return;
		final Class<?>[] classArgs = def.classArgs;
		final Class<?> classRtn = def.classRtn;
		final Type[] typeArgs = def.typeArgs;
		final Type typeRtn = def.typeRtn;
		GeneratorAdapter adapter = def.adapter;
		Label start = adapter.newLabel();
		adapter.mark(start);

		// reference returns other than Object and String are converted inside JavaProxy.call(), while the
		// PageContext is still alive
		final boolean convertRtn = !classRtn.isPrimitive() && classRtn != Object.class && classRtn != String.class;

		// if the result of "call" need castring, we have to do this here
		if (needCastring(classRtn)) {
			adapter.invokeStatic(CFML_ENGINE_FACTORY, GET_INSTANCE);
			adapter.invokeInterface(CFML_ENGINE, GET_JAVA_PROXY);
			adapter.checkCast(JAVA_PROXY_UTIL);
		}

		if (!convertRtn && type != TYPE_CFC) {
			adapter.invokeStatic(CFML_ENGINE_FACTORY, GET_INSTANCE);
			adapter.invokeInterface(CFML_ENGINE, GET_JAVA_PROXY);
			// the UDF call() only exists on JavaProxyUtilImpl, not on the loader interface
			adapter.checkCast(JAVA_PROXY_UTIL_IMPL);
		}

		// Java Proxy.call(cfc,"add",new Object[]{arg0})
		// config (first argument)
		Type owner = Type.getObjectType(className);
		adapter.loadThis();
		adapter.getField(owner, "config", CONFIG_TYPE);

		// cfc (second argument)
		adapter.loadThis();
		if (type == TYPE_CFC) adapter.getField(owner, "cfc", COMPONENT_TYPE);
		else adapter.getField(owner, "udf", Type.getType(UDF.class));

		// name (3th argument)
		adapter.push(src.getName());

		// declared return type
		if (type == TYPE_CFC) {
			// declared return type or null (raw CFML value)
			if (convertRtn) adapter.push(typeRtn);
			else adapter.push((String) null);
			// declared throws: the whitelist for unwrapping a CFML throw to a java throwable
			Class<?>[] exceptions = src.getExceptionClasses();
			Type classType = Type.getType(Class.class);
			adapter.push(exceptions.length);
			adapter.newArray(classType);
			for (int e = 0; e < exceptions.length; e++) {
				adapter.dup();
				adapter.push(e);
				adapter.push(Type.getType(exceptions[e]));
				adapter.arrayStore(classType);
			}
		}
		else if (convertRtn) adapter.push(typeRtn);

		// arguments (4th argument)
		ArrayVisitor av = new ArrayVisitor();
		av.visitBegin(adapter, Types.OBJECT, typeArgs.length);
		for (int y = 0; y < typeArgs.length; y++) {
			av.visitBeginItem(adapter, y);

			adapter.invokeStatic(CFML_ENGINE_FACTORY, GET_INSTANCE);
			adapter.invokeInterface(CFML_ENGINE, GET_JAVA_PROXY);
			// adapter.checkCast(JAVA_PROXY_UTIL);

			adapter.loadArg(y);
			if (classArgs[y] == boolean.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _BOOLEAN);
			else if (classArgs[y] == byte.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _BYTE);
			else if (classArgs[y] == char.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _CHAR);
			else if (classArgs[y] == double.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _DOUBLE);
			else if (classArgs[y] == float.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _FLOAT);
			else if (classArgs[y] == int.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _INT);
			else if (classArgs[y] == long.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _LONG);
			else if (classArgs[y] == short.class) adapter.invokeInterface(JAVA_PROXY_UTIL, _SHORT);
			else adapter.invokeInterface(JAVA_PROXY_UTIL, _OBJECT);

			av.visitEndItem(adapter);
		}
		av.visitEnd();
		if (type == TYPE_CFC) adapter.invokeStatic(JAVA_PROXY, CALL_CFC_DECLARED);
		else if (convertRtn) adapter.invokeStatic(JAVA_PROXY, CALL_UDF_RTN);
		else adapter.invokeVirtual(JAVA_PROXY_UTIL_IMPL, CALL_UDF);

		if (classRtn == boolean.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_BOOLEAN);
		else if (classRtn == byte.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_BYTE);
		else if (classRtn == char.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_CHAR);
		else if (classRtn == double.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_DOUBLE);
		else if (classRtn == float.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_FLOAT);
		else if (classRtn == int.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_INT);
		else if (classRtn == long.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_LONG);
		else if (classRtn == short.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_SHORT);
		else if (classRtn == void.class) adapter.pop();
		else if (classRtn == String.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_STRING);
		else adapter.checkCast(typeRtn);

		adapter.returnValue();
		adapter.endMethod();
	}

	private static boolean needCastring(Class<?> classRtn) {
		return classRtn == boolean.class || classRtn == byte.class || classRtn == char.class || classRtn == double.class || classRtn == float.class || classRtn == int.class
				|| classRtn == long.class || classRtn == short.class || classRtn == String.class;
	}
}
