package lucee.runtime.java;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import lucee.commons.lang.ExceptionUtil;
import lucee.runtime.Component;
import lucee.runtime.ComponentImpl;
import lucee.runtime.PageContext;
import lucee.runtime.engine.ThreadLocalPageContext;
import lucee.runtime.exp.ApplicationException;
import lucee.runtime.exp.PageException;
import lucee.runtime.component.Member;
import lucee.runtime.type.FunctionArgument;
import lucee.runtime.type.UDF;
import lucee.runtime.type.util.KeyConstants;
import lucee.runtime.op.Caster;
import lucee.runtime.op.Decision;
import lucee.runtime.type.Collection.Key;
import lucee.runtime.type.KeyImpl;
import lucee.runtime.reflection.Reflector;

/**
 * Dispatch helper for components that extend a java class (extends="java:X"). The generated proxy's
 * call() lands here: a java method on the base class is tried first, the CFML member as fallback.
 */
public final class JavaSuperUtil {

	static final int MAX_SCORE = 100;
	public static final String SUPER_BRIDGE_PREFIX = "$super$";


	// per-class method tables: reflection is static per class, only the args-dependent scoring is
	// per call (ClassValue keeps the cache weight-free for classloader disposal)
	private static final ClassValue<Map<String, List<Method>>> BASE_METHODS = new ClassValue<Map<String, List<Method>>>() {
		@Override
		protected Map<String, List<Method>> computeValue(Class<?> base) {
			Map<String, List<Method>> map = new HashMap<String, List<Method>>();
			// subclass view: public + protected up the hierarchy — getMethods() is public-only and
			// hides protected, which the generated proxy (a subclass) may legally invoke
			for (Class<?> c = base; c != null && c != Object.class; c = c.getSuperclass()) {
				for (Method m: c.getDeclaredMethods()) {
					int mod = m.getModifiers();
					if (Modifier.isStatic(mod)) continue;
					// an abstract base method cannot be invoked — the base cannot serve it, so the
					// component's own handling (onMissingMethod, then the function error) sees the name
					if (Modifier.isAbstract(mod)) continue;
					if (!Modifier.isPublic(mod) && !Modifier.isProtected(mod)) continue;
					if (isObjectGuard(m)) continue;
					String key = m.getName().toLowerCase(Locale.ENGLISH);
					List<Method> list = map.get(key);
					if (list == null) map.put(key, list = new ArrayList<Method>());
					list.add(m);
				}
			}
			return map;
		}
	};

	private static final ClassValue<Map<String, List<Method>>> SUPER_BRIDGES = new ClassValue<Map<String, List<Method>>>() {
		@Override
		protected Map<String, List<Method>> computeValue(Class<?> proxyClass) {
			Map<String, List<Method>> map = new HashMap<String, List<Method>>();
			for (Method m: proxyClass.getDeclaredMethods()) {
				if (!m.getName().startsWith(SUPER_BRIDGE_PREFIX)) continue;
				String key = m.getName().substring(SUPER_BRIDGE_PREFIX.length()).toLowerCase(Locale.ENGLISH);
				List<Method> list = map.get(key);
				if (list == null) map.put(key, list = new ArrayList<Method>());
				list.add(m);
			}
			return map;
		}
	};

	private static final ClassValue<List<Method>> DEFAULT_METHODS = new ClassValue<List<Method>>() {
		@Override
		protected List<Method> computeValue(Class<?> proxyClass) {
			List<Method> list = new ArrayList<Method>();
			Set<Class<?>> seen = new HashSet<Class<?>>();
			// walk the proxy class hierarchy (not only its direct interfaces): a java-extends base's
			// interfaces are inherited, and their default methods are served the same way
			for (Class<?> c = proxyClass; c != null && c != Object.class; c = c.getSuperclass()) {
				for (Class<?> iface: c.getInterfaces()) collectDefaultMethods(iface, list, seen);
			}
			return list;
		}
	};

	public static void collectDefaultMethods(Class<?> iface, List<Method> list, Set<Class<?>> seen) {
		if (!seen.add(iface)) return;
		for (Method m: iface.getMethods()) {
			if (m.isDefault()) list.add(m);
		}
		for (Class<?> parent: iface.getInterfaces()) collectDefaultMethods(parent, list, seen);
	}

	/**
	 * Java-factory path (ClassUtil.loadInstance on the generated proxy): run the CFML init once
	 * when it can be called with no arguments (no params, or every param has a default). An init
	 * with params lacking defaults belongs to the factory that has the args (AIEngineFactory calls
	 * init itself) — running it here too would double-init.
	 */
	public static void callNoArgInit(PageContext pc, Component cfc) throws PageException {
		if (!(cfc instanceof ComponentImpl)) return;
		Member m = ((ComponentImpl) cfc).getMember(ComponentImpl.ACCESS_PUBLIC, KeyConstants._init, false, false);
		if (!(m instanceof UDF)) return;
		FunctionArgument[] fa = ((UDF) m).getFunctionArguments();
		if (fa != null) for (FunctionArgument a: fa) {
			if (a.getDefaultType() == FunctionArgument.DEFAULT_TYPE_NULL) return;
		}
		cfc.call(pc, KeyConstants._init, new Object[0]);
	}


	public static Object call(PageContext pc, Component inner, Object proxy, Key name, Object[] args, int access) throws PageException {
		Method m = findBaseMethod(proxy, name.getString(), args);
		if (m == null) return inner.call(pc, access, name, args);
		return invokeBaseMethod(m, proxy, args);
	}

	/**
	 * super.x() into a Java base: shadowed methods use the gen-time $super$ INVOKESPECIAL bridge,
	 * un-shadowed methods dispatch on the base (no CFML override on that signature to recurse into).
	 */
	public static Object callSuper(PageContext pc, ComponentImpl inner, Key name, Object[] args) throws PageException {
		Object proxy = inner.getJavaProxy();
		if (proxy == null && inner.hasDirectJavaContract()) proxy = Reflector.componentToClass(pc, inner);
		if (proxy != null) {
			String n = name.getString();
			List<Method> bridges = superBridges(proxy, n);
			if (bridges != null) {
				Method m = bestFit(bridges, n, args);
				if (m != null) return invokeBaseMethod(m, proxy, args);
			}
			else if (!(inner.getMember(ComponentImpl.ACCESS_PUBLIC, name, false, false) instanceof UDF)) {
				Method m = findBaseMethod(proxy, n, args);
				if (m == null) m = findDefaultMethod(proxy, n, args);
				if (m != null) return invokeBaseMethod(m, proxy, args);
			}
		}
		throw new ApplicationException("component java contract=[" + inner.getJavaContract()
				+ "]: super has no method with name [" + name.getString() + "] matching " + (args == null ? 0 : args.length) + " argument(s)");
	}
	/**
	 * The base method serving this call, or null when the java base cannot: the component's own
	 * handling (onMissingMethod, then the function error) sees the name instead.
	 */
	public static Method findBaseMethod(Object proxy, String name, Object[] args) {
		Class<?> base = proxy.getClass().getSuperclass();
		return base == null || base == Object.class || args == null ? null : resolve(base, name, args);
	}

	/**
	 * A default interface method the component instance serves but the CFC does not define: the
	 * generated proxy class implements the interface without overriding the default, so the JVM
	 * resolves it on the instance — CFML dispatch has to find it the same way.
	 */
	public static Method findDefaultMethod(Object component, String name, Object[] args) {
		final Object[] fargs = args;
		List<Method> candidates = new ArrayList<Method>();
		// defaults inherited from the base's interfaces are served the same way; the table is
		// cached per proxy class, args-dependent scoring stays per call
		for (Method m: DEFAULT_METHODS.get(component.getClass())) {
			if (!m.getName().equalsIgnoreCase(name)) continue;
			if (score(m.getParameterTypes(), m.isVarArgs(), args) >= MAX_SCORE) continue;
			candidates.add(m);
		}
		if (candidates.isEmpty()) return null;
		Collections.sort(candidates, new Comparator<Method>() {
			public int compare(Method a, Method b) {
				int sa = score(a.getParameterTypes(), a.isVarArgs(), fargs);
				int sb = score(b.getParameterTypes(), b.isVarArgs(), fargs);
				if (sa != sb) return sa - sb;
				return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
			}
		});
		return candidates.get(0);
	}

	public static Object invokeBaseMethod(Method m, Object proxy, Object[] args) throws PageException {
		try {
			return m.invoke(proxy, convert(m.getParameterTypes(), m.isVarArgs(), args));
		}
		catch (InvocationTargetException e) {
			Throwable target = e.getTargetException();
			ExceptionUtil.rethrowIfNecessary(target);
			throw Caster.toPageException(target);
		}
		catch (IllegalAccessException e) {
			throw Caster.toPageException(e);
		}
		catch (IllegalArgumentException e) {
			throw Caster.toPageException(e);
		}
	}

	public static Object call(PageContext pc, Component inner, Object proxy, String name, Object[] args) throws PageException {
		return call(pc, inner, proxy, KeyImpl.getInstance(name), args, ComponentImpl.ACCESS_PUBLIC);
	}

	public static Object call(PageContext pc, Component inner, Object proxy, Key name, Object[] args) throws PageException {
		return call(pc, inner, proxy, name, args, ComponentImpl.ACCESS_PUBLIC);
	}

	private static Method resolve(Class<?> base, String name, Object[] args) {
		return bestFit(BASE_METHODS.get(base).get(name.toLowerCase(Locale.ENGLISH)), name, args);
	}

	public static List<Method> superBridges(Object proxy, String name) {
		return SUPER_BRIDGES.get(proxy.getClass()).get(name.toLowerCase(Locale.ENGLISH));
	}

	private static Method bestFit(List<Method> all, String name, Object[] args) {
		final String fname = name;
		final Object[] fargs = args;
		if (all == null || all.isEmpty()) return null;
		List<Method> candidates = new ArrayList<Method>(all.size());
		for (Method m: all) {
			if (!exposedName(m).equalsIgnoreCase(name)) continue;
			if (score(m.getParameterTypes(), m.isVarArgs(), args) >= MAX_SCORE) continue;

			if (!Modifier.isPublic(m.getModifiers())) m.setAccessible(true);
			candidates.add(m);
		}
		if (candidates.isEmpty()) return null;
		Collections.sort(candidates, new Comparator<Method>() {
			public int compare(Method a, Method b) {
				int sa = score(a.getParameterTypes(), a.isVarArgs(), fargs);
				int sb = score(b.getParameterTypes(), b.isVarArgs(), fargs);
				if (sa != sb) return sa - sb;
				int sp = compareSpecificity(a.getParameterTypes(), b.getParameterTypes());
				if (sp != 0) return sp;
				boolean ea = exposedName(a).equals(fname);
				boolean eb = exposedName(b).equals(fname);
				if (ea != eb) return ea ? -1 : 1;
				// varargs after fixed-arity on a tie
				if (a.isVarArgs() != b.isVarArgs()) return a.isVarArgs() ? 1 : -1;
				return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
			}
		});
		return candidates.get(0);
	}

	private static boolean isBridge(Method m) {
		return m.getName().startsWith(SUPER_BRIDGE_PREFIX);
	}

	private static String exposedName(Method m) {
		return isBridge(m) ? m.getName().substring(SUPER_BRIDGE_PREFIX.length()) : m.getName();
	}

	private static boolean isObjectGuard(Method m) {
		return m.getDeclaringClass() == Object.class && isObjectMethod(m.getName());
	}

	/**
	 * Object-protocol member names the java/CFML dispatch never shadows.
	 */
	public static boolean isObjectMethod(String name) {
		return "toString".equals(name) || "hashCode".equals(name) || "equals".equals(name) || "getClass".equals(name) || "clone".equals(name) || "finalize".equals(name)
				|| "notify".equals(name) || "notifyAll".equals(name) || "wait".equals(name);
	}

	static int compareSpecificity(Class<?>[] a, Class<?>[] b) {
		int res = 0;
		int len = Math.min(a.length, b.length);
		for (int i = 0; i < len; i++) {
			if (a[i] == b[i]) continue;
			if (b[i].isAssignableFrom(a[i])) {
				if (res == 0) res = -1;
			}
			else if (a[i].isAssignableFrom(b[i])) {
				if (res == 0) res = 1;
			}
		}
		return res;
	}

	static int score(Class<?>[] pts, boolean varargs, Object[] args) {
		if (!varargs) {
			if (pts.length != args.length) return MAX_SCORE;
			int s = 0;
			for (int i = 0; i < pts.length; i++) {
				int ps = scoreParam(pts[i], args[i]);
				if (ps >= MAX_SCORE) return MAX_SCORE;
				if (ps > s) s = ps;
			}
			return s;
		}
		int fixed = pts.length - 1;
		if (fixed < 0 || args.length < fixed) return MAX_SCORE;
		// direct array argument
		if (args.length == pts.length && isArrayCompatible(pts[fixed], args[fixed])) {
			int s = 0;
			for (int i = 0; i < pts.length; i++) {
				int ps = scoreParam(pts[i], args[i]);
				if (ps >= MAX_SCORE) return MAX_SCORE;
				if (ps > s) s = ps;
			}
			return s;
		}
		int s = 0;
		for (int i = 0; i < fixed; i++) {
			int ps = scoreParam(pts[i], args[i]);
			if (ps >= MAX_SCORE) return MAX_SCORE;
			if (ps > s) s = ps;
		}
		Class<?> comp = pts[fixed].getComponentType();
		if (comp == null) return MAX_SCORE;
		for (int i = fixed; i < args.length; i++) {
			int ps = scoreParam(comp, args[i]);
			if (ps >= MAX_SCORE) return MAX_SCORE;
			if (ps > s) s = ps;
		}
		return s + 1; // prefer fixed-arity over varargs when both fit
	}

	private static int scoreParam(Class<?> t, Object a) {
		if (a == null) return t.isPrimitive() ? MAX_SCORE : 0;
		if (t.isInstance(a)) return 0;
		if (t.isArray() && Decision.isArray(a)) return 1;
		if (castable(t, a)) return 1;
		return MAX_SCORE;
	}

	private static boolean isArrayCompatible(Class<?> t, Object a) {
		if (t.isInstance(a)) return true;
		return t.isArray() && Decision.isArray(a);
	}

	private static boolean castable(Class<?> t, Object a) {
		if (a == null) return false;
		if (t == String.class) return a instanceof String || Decision.isSimpleValue(a);
		if (t == boolean.class || t == Boolean.class) return a instanceof Boolean || a instanceof Number || a instanceof String;
		if (t == char.class || t == Character.class) {
			if (a instanceof Character) return true;
			return a instanceof String && ((String) a).length() == 1;
		}
		if (t == byte.class || t == Byte.class || t == short.class || t == Short.class || t == int.class || t == Integer.class || t == long.class || t == Long.class
				|| t == float.class || t == Float.class || t == double.class || t == Double.class) return isNumber(a);
		if (t.isInterface() && a instanceof Component) return true;
		return false;
	}

	private static boolean isNumber(Object a) {
		if (a instanceof Number) return true;
		if (a instanceof Boolean) return false;
		try {
			return Caster.toDouble(a) != null;
		}
		catch (Throwable t) {
			return false;
		}
	}

	/**
	 * Strict ctor fit — the 2026-12-23 decision: instance-assignable after
	 * unboxing/widening only. String→number, narrowing (double→float), anything→String
	 * stringify are no-fit. Method dispatch keeps the lenient score(); this is
	 * super-ctor selection only.
	 */
	private static int scoreCtor(Class<?>[] pts, boolean varargs, Object[] args) {
		if (!varargs) {
			if (pts.length != args.length) return MAX_SCORE;
			int s = 0;
			for (int i = 0; i < pts.length; i++) {
				int ps = scoreParamCtor(pts[i], args[i]);
				if (ps >= MAX_SCORE) return MAX_SCORE;
				if (ps > s) s = ps;
			}
			return s;
		}
		int fixed = pts.length - 1;
		if (fixed < 0 || args.length < fixed) return MAX_SCORE;
		if (args.length == pts.length && isArrayCompatible(pts[fixed], args[fixed])) {
			int s = 0;
			for (int i = 0; i < pts.length; i++) {
				int ps = scoreParamCtor(pts[i], args[i]);
				if (ps >= MAX_SCORE) return MAX_SCORE;
				if (ps > s) s = ps;
			}
			return s;
		}
		int s = 0;
		for (int i = 0; i < fixed; i++) {
			int ps = scoreParamCtor(pts[i], args[i]);
			if (ps >= MAX_SCORE) return MAX_SCORE;
			if (ps > s) s = ps;
		}
		Class<?> comp = pts[fixed].getComponentType();
		if (comp == null) return MAX_SCORE;
		for (int i = fixed; i < args.length; i++) {
			int ps = scoreParamCtor(comp, args[i]);
			if (ps >= MAX_SCORE) return MAX_SCORE;
			if (ps > s) s = ps;
		}
		return s + 1;
	}

	private static int scoreParamCtor(Class<?> t, Object a) {
		if (a == null) return t.isPrimitive() ? MAX_SCORE : 0;
		if (t.isInstance(a)) return 0;
		if (a instanceof String) return t == char.class || t == Character.class ? (((String) a).length() == 1 ? 0 : MAX_SCORE) : MAX_SCORE;
		if (a instanceof Boolean) return t == boolean.class || t == Boolean.class ? 0 : MAX_SCORE;
		if (a instanceof Number) {
			// unbox-exact 0, widening/Long→int 1 — the score encodes specificity (the
			// primitive-blind compareSpecificity can't rank int vs double); CFML integers
			// arrive as Long, and the decision lets them fit int ctors too
			if (t == double.class || t == Double.class) return (a instanceof Double) ? 0 : 1;
			if (t == int.class || t == Integer.class)
				return (a instanceof Integer) ? 0 : (a instanceof Long || a instanceof Short || a instanceof Byte) ? 1 : MAX_SCORE;
			if (t == long.class || t == Long.class)
				return (a instanceof Long) ? 0 : (a instanceof Integer || a instanceof Short || a instanceof Byte) ? 1 : MAX_SCORE;
			return MAX_SCORE;
		}
		if (t.isArray() && Decision.isArray(a)) return 1;
		return MAX_SCORE;
	}

	static Object[] convert(Class<?>[] pts, boolean varargs, Object[] args) throws PageException {
		if (!varargs) {
			Object[] out = new Object[pts.length];
			for (int i = 0; i < pts.length; i++)
				out[i] = convertParam(pts[i], args[i]);
			return out;
		}
		int fixed = pts.length - 1;
		if (args.length == pts.length && isArrayCompatible(pts[fixed], args[fixed])) {
			Object[] out = new Object[pts.length];
			for (int i = 0; i < pts.length; i++)
				out[i] = convertParam(pts[i], args[i]);
			return out;
		}
		Object[] out = new Object[pts.length];
		for (int i = 0; i < fixed; i++)
			out[i] = convertParam(pts[i], args[i]);
		Class<?> comp = pts[fixed].getComponentType();
		int len = args.length - fixed;
		Object arr = comp == null ? null : Array.newInstance(comp, len);
		if (arr != null) {
			for (int i = 0; i < len; i++)
				Array.set(arr, i, convertParam(comp, args[fixed + i]));
		}
		out[fixed] = arr;
		return out;
	}

	private static Object convertParam(Class<?> t, Object a) throws PageException {
		if (a == null) return null;
		if (t.isInstance(a)) return a;
		if (t.isInterface() && a instanceof Component) return Caster.castTo(ThreadLocalPageContext.get(), t, a);
		if (t == String.class) return Caster.toString(a);
		if (t == boolean.class || t == Boolean.class) {
			Boolean b = Caster.toBoolean(a, null);
			if (b != null) return b;
			throw new ApplicationException("cannot convert [" + Caster.toString(a, null) + "] to boolean");
		}
		if (t == char.class || t == Character.class) {
			String s = Caster.toString(a, null);
			if (s != null && s.length() == 1) return Character.valueOf(s.charAt(0));
			throw new ApplicationException("cannot convert [" + Caster.toString(a, null) + "] to char");
		}
		if (t == byte.class || t == Byte.class) return Byte.valueOf(Caster.toByteValue(a));
		if (t == short.class || t == Short.class) return Short.valueOf(Caster.toShortValue(a));
		if (t == int.class || t == Integer.class) return Integer.valueOf(Caster.toIntValue(a));
		if (t == long.class || t == Long.class) return Long.valueOf(Caster.toLongValue(a));
		if (t == float.class || t == Float.class) return Caster.toFloatValue(a);
		if (t == double.class || t == Double.class) return Double.valueOf(Caster.toDoubleValue(a));
		if (t.isArray()) return toNativeArray(t, a);
		return a;
	}


	private static Object toNativeArray(Class<?> t, Object a) throws PageException {
		if (t.isInstance(a)) return a;
		if (!Decision.isArray(a)) return a;
		lucee.runtime.type.Array src = Caster.toArray(a);
		int len = src.size();
		Class<?> comp = t.getComponentType();
		Object out = Array.newInstance(comp, len);
		for (int i = 0; i < len; i++)
			Array.set(out, i, convertParam(comp, src.get(i + 1, null)));
		return out;
	}

	/**
	 * Super-ctor passthrough: the generated proxy ctor asks which base constructor fits these args —
	 * same arity, strict fit (instance-assignable after unboxing/widening — no coercion,
	 * no narrowing), then most specific, then signature order.
	 * Returns the selection (index into superCtorCandidates() + converted args copy) or null when
	 * nothing fits. A varargs-only match returns the selection with varargs=true — the
	 * generated ctor branch packs the tail into the array.
	 */
	public static SuperCtor selectSuperCtor(Class<?> base, Object[] args) throws PageException {
		Constructor<?>[] ctors = superCtorCandidates(base);
		final Object[] fargs = args;
		List<Constructor<?>> candidates = new ArrayList<Constructor<?>>();
		for (Constructor<?> c: ctors) {
			if (c.isVarArgs()) continue;
			if (scoreCtor(c.getParameterTypes(), false, args) >= MAX_SCORE) continue;
			candidates.add(c);
		}
		if (candidates.isEmpty()) {
			List<Constructor<?>> varargs = new ArrayList<Constructor<?>>();
			for (Constructor<?> c: ctors) {
				if (c.isVarArgs() && scoreCtor(c.getParameterTypes(), true, args) < MAX_SCORE) varargs.add(c);
			}
			if (varargs.isEmpty()) return null;
			Collections.sort(varargs, new Comparator<Constructor<?>>() {
				public int compare(Constructor<?> a, Constructor<?> b) {
					int sa = scoreCtor(a.getParameterTypes(), true, fargs);
					int sb = scoreCtor(b.getParameterTypes(), true, fargs);
					if (sa != sb) return sa - sb;
					// more fixed parameters is more specific when both fit by variable arity
					if (a.getParameterTypes().length != b.getParameterTypes().length) return b.getParameterTypes().length - a.getParameterTypes().length;
					int sp = compareSpecificity(a.getParameterTypes(), b.getParameterTypes());
					if (sp != 0) return sp;
					return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
				}
			});
			Constructor<?> va = varargs.get(0);
			int vIndex = -1;
			for (int i = 0; i < ctors.length; i++) {
				if (ctors[i].equals(va)) { vIndex = i; break; }
			}
			if (vIndex < 0) return null;
			// pack the tail in the generated ctor branch — raw args go, the branch builds the array
			return new SuperCtor(vIndex, args, true);
		}
		Collections.sort(candidates, new Comparator<Constructor<?>>() {
			public int compare(Constructor<?> a, Constructor<?> b) {
				int sa = scoreCtor(a.getParameterTypes(), false, fargs);
				int sb = scoreCtor(b.getParameterTypes(), false, fargs);
				if (sa != sb) return sa - sb;
				int sp = compareSpecificity(a.getParameterTypes(), b.getParameterTypes());
				if (sp != 0) return sp;
				return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
			}
		});
		Constructor<?> best = candidates.get(0);
		int index = -1;
		for (int i = 0; i < ctors.length; i++) {
			if (ctors[i].equals(best)) {
				index = i;
				break;
			}
		}
		if (index < 0) return null;
		return new SuperCtor(index, convert(best.getParameterTypes(), false, args));
	}

	public static final class SuperCtor {
		public final int index;
		public final Object[] args;
		public final boolean varargs;

		SuperCtor(int index, Object[] args) {
			this(index, args, false);
		}

		SuperCtor(int index, Object[] args, boolean varargs) {
			this.index = index;
			this.args = args;
			this.varargs = varargs;
		}
	}

	/**
	 * Candidate super constructors in a deterministic order: public/protected (a subclass proxy may
	 * legally call them), sorted by arity then parameter type names — the generated branch chain and
	 * selectSuperCtor() must agree on indices.
	 */
	public static Constructor<?>[] superCtorCandidates(Class<?> base) {
		Constructor<?>[] all = base.getDeclaredConstructors();
		List<Constructor<?>> list = new ArrayList<Constructor<?>>();
		for (Constructor<?> c: all) {
			int mod = c.getModifiers();
			if (Modifier.isPublic(mod) || Modifier.isProtected(mod)) list.add(c);
		}
		Collections.sort(list, new Comparator<Constructor<?>>() {
			public int compare(Constructor<?> a, Constructor<?> b) {
				if (a.getParameterTypes().length != b.getParameterTypes().length) return a.getParameterTypes().length - b.getParameterTypes().length;
				return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
			}
		});
		return list.toArray(new Constructor<?>[0]);
	}

	/**
	 * Returned (not thrown) for the generated ctor's no-match branch so the bytecode can athrow it.
	 */
	public static PageException noSuperCtorError(Class<?> base, int arity) {
		return new ApplicationException("component extends=[" + base.getName() + "]: no public or protected constructor matching " + arity + " argument(s)");
	}
}
