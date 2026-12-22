package lucee.runtime.java;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import lucee.runtime.Component;
import lucee.runtime.PageContext;
import lucee.runtime.exp.PageException;
import lucee.runtime.op.Caster;
import lucee.runtime.type.Collection.Key;
import lucee.runtime.ComponentImpl;

/**
 * Dispatch helper for components that extend a java class (extends="java:X"). The generated proxy's
 * call() lands here: a java method on the base class is tried first, the CFML member as fallback.
 */
public final class JavaSuperUtil {

	public static Object call(PageContext pc, Component inner, Object proxy, Key name, Object[] args, int access) throws PageException {
		Class<?> base = proxy.getClass().getSuperclass();
		Method m = base == null || base == Object.class ? null : resolve(base, name.getString(), args);
		if (m == null) return inner.call(pc, access, name, args);
		try {
			return m.invoke(proxy, convert(m.getParameterTypes(), args));
		}
		catch (InvocationTargetException e) {
			throw Caster.toPageException(e.getTargetException());
		}
		catch (IllegalAccessException e) {
			throw Caster.toPageException(e);
		}
	}

	public static Object call(PageContext pc, Component inner, Object proxy, String name, Object[] args) throws PageException {
		return call(pc, inner, proxy, lucee.runtime.type.KeyImpl.getInstance(name), args, ComponentImpl.ACCESS_PUBLIC);
	}


	public static Object call(PageContext pc, Component inner, Object proxy, Key name, Object[] args) throws PageException {
		return call(pc, inner, proxy, name, args, ComponentImpl.ACCESS_PUBLIC);
	}


	private static Method resolve(Class<?> base, String name, Object[] args) throws PageException {
		Method best = null;
		int bestScore = 3;
		for (Method m: base.getMethods()) {
			if (!m.getName().equals(name) || m.isVarArgs()) continue;
			Class<?>[] pts = m.getParameterTypes();
			if (pts.length != args.length) continue;
			int score = score(pts, args);
			if (score < bestScore) {
				bestScore = score;
				best = m;
				if (score == 0) break;
			}
		}
		return best;
	}

	private static int score(Class<?>[] pts, Object[] args) throws PageException {
		int score = 0;
		for (int i = 0; i < pts.length; i++) {
			if (args[i] == null) {
				if (pts[i].isPrimitive()) return 9;
				continue;
			}
			if (pts[i].isInstance(args[i])) continue;
			if (castable(pts[i], args[i])) score = 1;
			else return 9;
		}
		return score;
	}

	private static boolean castable(Class<?> t, Object a) throws PageException {
		if (t == String.class || t == boolean.class || t == Boolean.class) return true;
		if (t == int.class || t == Integer.class || t == long.class || t == Long.class || t == double.class || t == Double.class) return Caster.toDouble(a) != null;
		return false;
	}

	private static Object[] convert(Class<?>[] pts, Object[] args) throws PageException {
		Object[] out = new Object[pts.length];
		for (int i = 0; i < pts.length; i++) {
			Class<?> t = pts[i];
			if (t == String.class) out[i] = Caster.toString(args[i]);
			else if (t == boolean.class || t == Boolean.class) out[i] = Caster.toBooleanValue(args[i], false);
			else if (t == int.class || t == Integer.class) out[i] = Caster.toIntValue(args[i], 0);
			else if (t == long.class || t == Long.class) out[i] = Caster.toLongValue(args[i], 0L);
			else if (t == double.class || t == Double.class) out[i] = Caster.toDouble(args[i], 0d);
			else out[i] = args[i];
		}
		return out;
	}

}