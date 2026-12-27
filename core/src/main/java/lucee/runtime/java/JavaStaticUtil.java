package lucee.runtime.java;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import lucee.commons.io.SystemUtil;
import lucee.commons.lang.ExceptionUtil;
import lucee.commons.lang.StringUtil;
import lucee.runtime.ComponentImpl;
import lucee.runtime.PageContext;
import lucee.runtime.engine.ThreadLocalPageContext;
import lucee.runtime.exp.PageException;
import lucee.runtime.op.Caster;
import lucee.runtime.type.Collection.Key;
import lucee.runtime.type.Struct;
import lucee.runtime.type.util.ComponentUtil;
import lucee.runtime.type.util.KeyConstants;
import lucee.runtime.type.util.ListUtil;
import lucee.commons.lang.ClassUtil;

/**
 * Static surface of a java-extends component for CFML `::` access: public + protected java statics on
 * the base class hierarchy, its interfaces and the component's implementsJava interfaces.
 */
public final class JavaStaticUtil {

	public static final Object NOT_FOUND = new Object();

	private static final Object[] EMPTY = new Object[0];

	private static final ClassValue<Map<String, List<Field>>> FIELDS = new ClassValue<Map<String, List<Field>>>() {
		@Override
		protected Map<String, List<Field>> computeValue(Class<?> clazz) {
			Map<String, List<Field>> map = new HashMap<String, List<Field>>();
			for (Field f: clazz.getDeclaredFields()) {
				int mod = f.getModifiers();
				if (!Modifier.isStatic(mod)) continue;
				if (!Modifier.isPublic(mod) && !Modifier.isProtected(mod)) continue;
				String key = f.getName().toLowerCase(Locale.ENGLISH);
				List<Field> list = map.get(key);
				if (list == null) map.put(key, list = new ArrayList<Field>());
				list.add(f);
			}
			return map;
		}
	};

	private static final ClassValue<Map<String, List<Method>>> METHODS = new ClassValue<Map<String, List<Method>>>() {
		@Override
		protected Map<String, List<Method>> computeValue(Class<?> clazz) {
			Map<String, List<Method>> map = new HashMap<String, List<Method>>();
			for (Method m: clazz.getDeclaredMethods()) {
				int mod = m.getModifiers();
				if (!Modifier.isStatic(mod)) continue;
				if (!Modifier.isPublic(mod) && !Modifier.isProtected(mod)) continue;
				String key = m.getName().toLowerCase(Locale.ENGLISH);
				List<Method> list = map.get(key);
				if (list == null) map.put(key, list = new ArrayList<Method>());
				list.add(m);
			}
			return map;
		}
	};

	public static Object get(PageContext pc, ComponentImpl cfc, Key key, Object defaultValue) throws PageException {
		if (!hasContract(pc, cfc)) return defaultValue;
		String name = key.getString();
		Field f = findField(pc, cfc, name);
		if (f != null) {
			try {
				if (!Modifier.isPublic(f.getModifiers()) || !Modifier.isPublic(f.getDeclaringClass().getModifiers())) f.setAccessible(true);
				return f.get(null);
			}
			catch (Exception e) {
				ExceptionUtil.rethrowIfNecessary(e);
				throw Caster.toPageException(e);
			}
		}
		Method g = findGetter(pc, cfc, name);
		if (g != null) return invoke(g, EMPTY);
		return defaultValue;
	}

	public static Object invoke(PageContext pc, ComponentImpl cfc, Key key, Object[] args, Struct namedArgs, Object defaultValue) throws PageException {
		if (!hasContract(pc, cfc)) return defaultValue;
		Object[] a = args;
		if (a == null) {
			if (namedArgs != null) {
				List<Object> values = new ArrayList<Object>();
				Iterator<Object> it = namedArgs.valueIterator();
				while (it.hasNext())
					values.add(it.next());
				a = values.toArray(new Object[values.size()]);
			}
			else a = EMPTY;
		}
		Method m = findMethod(pc, cfc, key.getString(), a);
		if (m == null) return defaultValue;
		return invoke(m, a);
	}

	public static boolean exists(PageContext pc, ComponentImpl cfc, Key key) {
		if (!hasContract(pc, cfc)) return false;
		String name = key.getString();
		if (findField(pc, cfc, name) != null) return true;
		if (findGetter(pc, cfc, name) != null) return true;
		for (Class<?> target: targets(pc, cfc)) {
			Map<String, List<Method>> map = METHODS.get(target);
			List<Method> list = map.get(name.toLowerCase(Locale.ENGLISH));
			if (list != null && !list.isEmpty()) return true;
		}
		return false;
	}

	public static String missNote(PageContext pc, ComponentImpl cfc) {
		if (!hasContract(pc, cfc)) return "";
		Class<?> base = cfc.getJavaSuperClass();
		if (base != null) return "; the Java base [" + base.getName() + "] cannot serve it either";
		String impl = implementsJava(pc, cfc);
		if (impl != null) return "; the Java contract [" + impl + "] cannot serve it either";
		return "";
	}

	private static Field findField(PageContext pc, ComponentImpl cfc, String name) {
		String lower = name.toLowerCase(Locale.ENGLISH);
		for (Class<?> target: targets(pc, cfc)) {
			List<Field> list = FIELDS.get(target).get(lower);
			if (list == null || list.isEmpty()) continue;
			for (Field f: list) {
				if (f.getName().equals(name)) return f;
			}
			return list.get(0);
		}
		return null;
	}

	private static Method findGetter(PageContext pc, ComponentImpl cfc, String prop) {
		String uc = StringUtil.ucFirst(prop);
		Method m = findMethod(pc, cfc, "get" + uc, EMPTY);
		if (m != null && m.getReturnType() != void.class) return m;
		m = findMethod(pc, cfc, "is" + uc, EMPTY);
		if (m != null) {
			Class<?> rt = m.getReturnType();
			if (rt == boolean.class || rt == Boolean.class) return m;
		}
		return null;
	}

	private static Method findMethod(PageContext pc, ComponentImpl cfc, String name, Object[] args) {
		final String fName = name;
		final Object[] fArgs = args;
		String lower = name.toLowerCase(Locale.ENGLISH);
		List<Method> candidates = new ArrayList<Method>();
		for (Class<?> target: targets(pc, cfc)) {
			List<Method> list = METHODS.get(target).get(lower);
			if (list == null) continue;
			for (Method m: list) {
				if (!m.getName().equalsIgnoreCase(fName)) continue;
				if (JavaSuperUtil.score(m.getParameterTypes(), m.isVarArgs(), fArgs) >= JavaSuperUtil.MAX_SCORE) continue;
				candidates.add(m);
			}
		}
		if (candidates.isEmpty()) return null;
		Collections.sort(candidates, new Comparator<Method>() {
			@Override
			public int compare(Method a, Method b) {
				int sa = JavaSuperUtil.score(a.getParameterTypes(), a.isVarArgs(), fArgs);
				int sb = JavaSuperUtil.score(b.getParameterTypes(), b.isVarArgs(), fArgs);
				if (sa != sb) return sa - sb;
				int sp = JavaSuperUtil.compareSpecificity(a.getParameterTypes(), b.getParameterTypes());
				if (sp != 0) return sp;
				boolean ea = a.getName().equals(fName);
				boolean eb = b.getName().equals(fName);
				if (ea != eb) return ea ? -1 : 1;
				if (a.isVarArgs() != b.isVarArgs()) return a.isVarArgs() ? 1 : -1;
				return Arrays.toString(a.getParameterTypes()).compareTo(Arrays.toString(b.getParameterTypes()));
			}
		});
		return candidates.get(0);
	}

	private static Object invoke(Method m, Object[] args) throws PageException {
		try {
			if (!Modifier.isPublic(m.getModifiers()) || !Modifier.isPublic(m.getDeclaringClass().getModifiers())) m.setAccessible(true);
			return m.invoke(null, JavaSuperUtil.convert(m.getParameterTypes(), m.isVarArgs(), args));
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

	private static List<Class<?>> targets(PageContext pc, ComponentImpl cfc) {
		List<Class<?>> out = new ArrayList<Class<?>>();
		Set<Class<?>> seen = new HashSet<Class<?>>();
		Class<?> base = cfc.getJavaSuperClass();
		if (base != null) {
			for (Class<?> c = base; c != null && c != Object.class; c = c.getSuperclass()) {
				if (seen.add(c)) out.add(c);
			}
			for (Class<?> c = base; c != null && c != Object.class; c = c.getSuperclass()) {
				for (Class<?> iface: c.getInterfaces()) {
					addInterface(iface, out, seen);
				}
			}
		}
		pc = ThreadLocalPageContext.get(pc);
		if (pc != null) {
			String impl = implementsJava(pc, cfc);
			if (impl != null) {
				try {
					ClassLoader cl = ComponentUtil.getClassLoader(pc, cfc, SystemUtil.getCoreClassLoader());
					for (String part: ListUtil.listToStringArray(impl, ',')) {
						Class<?> iface = ClassUtil.loadClass(cl, part.trim(), null);
						if (iface != null) addInterface(iface, out, seen);
					}
				}
				catch (Exception e) {
					ExceptionUtil.rethrowIfNecessary(e);
				}
			}
		}
		return out;
	}

	private static void addInterface(Class<?> iface, List<Class<?>> out, Set<Class<?>> seen) {
		if (!seen.add(iface)) return;
		out.add(iface);
		for (Class<?> parent: iface.getInterfaces()) {
			addInterface(parent, out, seen);
		}
	}

	private static boolean hasContract(PageContext pc, ComponentImpl cfc) {
		if (cfc.getJavaSuperClass() != null) return true;
		PageContext p = ThreadLocalPageContext.get(pc);
		return p != null && cfc.hasJavaContract(p);
	}

	private static String implementsJava(PageContext pc, ComponentImpl cfc) {
		pc = ThreadLocalPageContext.get(pc);
		if (pc == null) return null;
		try {
			Struct md = cfc.getMetaData(pc);
			if (md == null) return null;
			Object o = md.get(KeyConstants._implementsjava, null);
			if (o == null) return null;
			String str = Caster.toString(o, null);
			if (StringUtil.isEmpty(str, true)) return null;
			return str.trim();
		}
		catch (PageException pe) {
			return null;
		}
	}

}
