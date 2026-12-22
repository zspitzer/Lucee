package lucee.runtime.java;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import lucee.runtime.exp.ApplicationException;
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

	/**
	 * Super-ctor passthrough: the generated proxy ctor asks which base constructor fits these
	 * args — same arity, best score (the house best-guess: instance-fits, castable, never
	 * ambiguous-fail), deterministic tie-break by parameter type names. Casts args in place for
	 * the chosen ctor so the generated branch can CHECKCAST safely. Returns the index into
	 * superCtorCandidates(), or -1 when nothing fits.
	 */
	public static int selectSuperCtor(Class<?> base, Object[] args) throws PageException {
		Constructor<?>[] ctors = superCtorCandidates(base);
		int best = -1;
		int bestScore = 3;
		for (int i = 0; i < ctors.length; i++) {
			Constructor<?> c = ctors[i];
			if (c.isVarArgs()) continue;
			Class<?>[] pts = c.getParameterTypes();
			if (pts.length != args.length) continue;
			int score = score(pts, args);
			if (score < bestScore) {
				bestScore = score;
				best = i;
				if (score == 0) break;
			}
		}
		if (best >= 0) {
			Object[] cast = convert(ctors[best].getParameterTypes(), args);
			System.arraycopy(cast, 0, args, 0, cast.length);
		}
		return best;
	}

	/**
	 * Candidate super constructors in a deterministic order: public/protected (a subclass proxy
	 * may legally call them), sorted by arity then parameter type names — the generated branch
	 * chain and selectSuperCtor() must agree on indices.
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