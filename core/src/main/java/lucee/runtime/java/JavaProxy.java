/**
 *
 * Copyright (c) 2014, the Railo Company Ltd. All rights reserved.
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either 
 * version 2.1 of the License, or (at your option) any later version.
 * 
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 * 
 * You should have received a copy of the GNU Lesser General Public 
 * License along with this library.  If not, see <http://www.gnu.org/licenses/>.
 * 
 **/
package lucee.runtime.java;

import java.lang.reflect.Modifier;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.Calendar;
import java.util.Date;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;

import lucee.commons.lang.StringUtil;
import lucee.runtime.Component;
import lucee.runtime.PageContext;
import lucee.runtime.ComponentImpl;
import lucee.runtime.config.ConfigWeb;
import lucee.runtime.engine.ThreadLocalPageContext;
import lucee.runtime.exp.PageExceptionImpl;
import lucee.runtime.exp.ExpressionException;
import lucee.runtime.exp.PageException;
import lucee.runtime.exp.PageRuntimeException;
import lucee.runtime.op.Caster;
import lucee.runtime.op.Decision;
import lucee.runtime.reflection.Reflector;
import lucee.runtime.thread.ThreadUtil;
import lucee.runtime.type.Array;
import lucee.runtime.type.Collection;
import lucee.runtime.type.KeyImpl;
import lucee.runtime.type.Query;
import lucee.runtime.type.QueryColumn;
import lucee.runtime.type.Struct;
import lucee.runtime.type.StructImpl;
import lucee.runtime.type.UDF;
import lucee.runtime.type.util.ArrayUtil;

/**
 * creates a Java Proxy for components, so you can use componets as java classes following a certain
 * interface or class
 */
public final class JavaProxy {

	public static Object call(ConfigWeb config, Component cfc, String methodName, Object... arguments) {
		return call(config, cfc, methodName, (Class<?>) null, arguments);
	}

	/**
	 * called by the generated proxy for reference return types, converts the result to the declared
	 * return type while the PageContext is still alive
	 */
	public static Object call(ConfigWeb config, Component cfc, String methodName, Class<?> rtn, Object[] arguments) {
		return call(config, cfc, methodName, rtn, null, arguments);
	}

	/**
	 * called by the generated proxy: converts the result to the declared return type and unwraps a
	 * CFML throw to a throwable from the method's declared throws clause (legacy PageRuntimeException
	 * when declaredThrows is null — closures/old call shape)
	 */
	public static Object call(ConfigWeb config, Component cfc, String methodName, Class<?> rtn, Class<?>[] declaredThrows, Object[] arguments) {
		boolean unregister = false;
		PageContext pc = null;
		PageException pe = null;
		Object value = null;
		try {
			pc = ThreadLocalPageContext.get();
			// create PageContext if necessary
			if (pc == null) {
				// config is transient on the generated wrapper — null after Java deserialization
				if (config == null) config = ThreadLocalPageContext.getConfigWeb();
				pc = ThreadUtil.createDummyPageContext(config);
				unregister = true;
				pc.addPageSource(cfc.getPageSource(), true);
			}
			try {
				value = cfc.call(pc, methodName, arguments);
			}
			catch (PageException p) {
				pe = p;
			}
			if (pe == null && rtn != null) value = toReturnType(pc, value, rtn, "function [" + methodName + "] of component [" + cfc.getAbsName() + "]", methodName);
		}
		catch (PageException p) {
			throw new PageRuntimeException(p);
		}
		finally {
			if (unregister) config.getFactory().releaseLuceePageContext(pc, true);
		}
		if (pe != null) {
			throwOrWrap(cfc, methodName, pe, declaredThrows);
			return null;
		}
		return value;
	}

	private static void throwOrWrap(Component cfc, String methodName, PageException pe, Class<?>[] declaredThrows) {
		if (declaredThrows == null) throw new PageRuntimeException(pe);

		String source = "function [" + methodName + "] of component [" + cfc.getAbsName() + "]";
		// 1. a real Throwable in the cause chain matching a declared type
		Throwable t = pe.getCause();
		for (int depth = 0; t != null && depth < 32; depth++, t = t.getCause()) {
			for (Class<?> d: declaredThrows) {
				if (d.isInstance(t)) sneakyThrow(t);
			}
		}
		// 1b. the CFML exception itself is legal under a broad declared throws (Exception, Throwable, ...)
		for (Class<?> d: declaredThrows) {
			if (d.isInstance(pe)) sneakyThrow(pe);
		}

		// 2. a CFML label naming a declared class: throw(type="java.io.IOException")
		String type = pe instanceof PageExceptionImpl ? ((PageExceptionImpl) pe).getCustomTypeAsString() : pe.getClass().getName();
		if (type != null) {
			for (Class<?> d: declaredThrows) {
				if (d.getName().equals(type)) {
					Throwable synth = synthesize(d, pe);
					if (synth != null) sneakyThrow(synth);
				}
			}
		}
		throw new UndeclaredThrowableException(pe,
				source + " threw [" + type + ": " + pe.getMessage() + "], which is not one of the declared throws " + declaredNames(declaredThrows));
	}

	private static Throwable synthesize(Class<?> declared, PageException pe) {
		if (!Throwable.class.isAssignableFrom(declared) || declared.isInterface() || Modifier.isAbstract(declared.getModifiers())) return null;
		try {
			java.lang.reflect.Constructor<?> c = declared.getConstructor(String.class);
			Throwable t = (Throwable) c.newInstance(pe.getMessage());
			if (t.getCause() == null) initCauseQuietly(t, pe);
			return t;
		}
		catch (Throwable first) {}
		try {
			Throwable t = (Throwable) declared.getDeclaredConstructor().newInstance();
			initCauseQuietly(t, pe);
			return t;
		}
		catch (Throwable second) {
			return null;
		}
	}

	private static void initCauseQuietly(Throwable t, Throwable cause) {
		try {
			t.initCause(cause);
		}
		catch (Throwable ignore) {}
	}

	private static String declaredNames(Class<?>[] declaredThrows) {
		if (declaredThrows.length == 0) return "(none declared)";
		StringBuilder sb = new StringBuilder("[");
		for (int i = 0; i < declaredThrows.length; i++) {
			if (i > 0) sb.append(", ");
			sb.append(declaredThrows[i].getName());
		}
		return sb.append(']').toString();
	}

	@SuppressWarnings("unchecked")
	private static <T extends Throwable> void sneakyThrow(Throwable t) throws T {
		throw (T) t;
	}

	public static Object call(ConfigWeb config, UDF udf, String methodName, Object[] arguments) {
		return call(config, udf, methodName, null, arguments);
	}

	public static Object call(ConfigWeb config, UDF udf, String methodName, Class<?> rtn, Object[] arguments) {
		boolean unregister = false;
		PageContext pc = null;
		try {
			pc = ThreadLocalPageContext.get();
			// create PageContext if necessary
			if (pc == null) {
				pc = ThreadUtil.createDummyPageContext(config);
				unregister = true;
				// pc.addPageSource(udf.getPageSource(), true);
			}
			Object value = udf.call(pc, KeyImpl.init(methodName), arguments, true);
			if (rtn == null) return value;
			return toReturnType(pc, value, rtn, "function [" + udf.getFunctionName() + "] used as Java method [" + methodName + "]", methodName);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
		finally {
			if (unregister) config.getFactory().releaseLuceePageContext(pc, true);
		}
	}

	private static Object toReturnType(PageContext pc, Object value, Class<?> rtn, String source, String methodName) throws PageException {
		if (value == null || rtn.isInstance(value)) return value;
		try {
			return _toReturnType(pc, value, rtn);
		}
		catch (PageException | IllegalArgumentException e) {
			ExpressionException ee = new ExpressionException(source + " returned [" + describe(value) + "], but the Java method [" + methodName + "] declares return type ["
					+ Caster.toClassName(rtn) + "]" + hint(value, rtn), e.getMessage());
			ee.initCause(e);
			throw ee;
		}
	}

	private static Object _toReturnType(PageContext pc, Object value, Class<?> rtn) throws PageException {
		if (value == null || rtn.isInstance(value)) return value;
		// a java-extends component's CFML `return this` yields the inner ComponentImpl; when the
		// declared java return is the base (or a supertype the wrapper is-a), re-wrap to the bound
		// proxy so the bridge's CHECKCAST sees the subclass — toJavaProxy returns the cached same
		// instance (identity clone)
		if (value instanceof ComponentImpl) {
			ComponentImpl ci = (ComponentImpl) value;
			Class<?> base = ci.getJavaSuperClass();
			if (base != null && rtn.isAssignableFrom(base)) {
				Object cached = ci.getJavaProxy();
				if (rtn.isInstance(cached)) return cached;
				Object proxy = Reflector.toJavaProxy(pc, ci, new Object[0]);
				if (rtn.isInstance(proxy)) return proxy;
			}
		}
		// byte[] is binary, castTo() converts it (base64 and others) with toBinary()
		if (rtn.isArray() && rtn != byte[].class) {
			Class<?> componentType = rtn.getComponentType();
			Array src = Caster.toArray(value);
			int len = src.size();
			Object trg = java.lang.reflect.Array.newInstance(componentType, len);
			for (int i = 0; i < len; i++) {
				java.lang.reflect.Array.set(trg, i, _toReturnType(pc, src.get(i + 1, null), componentType));
			}
			return trg;
		}
		return Caster.castTo(pc, rtn, value);
	}

	private static String describe(Object value) {
		if (value instanceof Component) return "component " + ((Component) value).getAbsName();
		if (Decision.isSimpleValue(value)) return Caster.toTypeName(value) + " " + StringUtil.max(Caster.toString(value, ""), 100);
		return Caster.toTypeName(value);
	}

	// only a component has a known working alternative, for any other value the message stops at what came back
	private static String hint(Object value, Class<?> rtn) {
		if (value instanceof Component && rtn.isInterface()) {
			return "; wrap component [" + ((Component) value).getAbsName() + "] yourself before returning it: createDynamicProxy( component, [ \"" + rtn.getName() + "\" ] )";
		}
		return "";
	}

	public static boolean toBoolean(Object obj) {
		try {
			return Caster.toBooleanValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static float toFloat(Object obj) {
		try {
			return Caster.toFloatValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static int toInt(Object obj) {
		try {
			return Caster.toIntValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static double toDouble(Object obj) {
		try {
			return Caster.toDoubleValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static long toLong(Object obj) {
		try {
			return Caster.toLongValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static char toChar(Object obj) {
		try {
			return Caster.toCharValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static byte toByte(Object obj) {
		try {
			return Caster.toByteValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static short toShort(Object obj) {
		try {
			return Caster.toShortValue(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static String toString(Object obj) {
		try {
			return Caster.toString(obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static Object to(Object obj, Class clazz) {
		try {
			return Caster.castTo(ThreadLocalPageContext.get(), clazz, obj);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static Object to(Object obj, String className) {
		try {
			return Caster.castTo(ThreadLocalPageContext.get(), className, obj, false);
		}
		catch (PageException pe) {
			throw new PageRuntimeException(pe);
		}
	}

	public static Object toCFML(boolean value) {
		return value ? Boolean.TRUE : Boolean.FALSE;
	}

	public static Object toCFML(byte value) {
		return Caster.toDouble(value);
	}

	public static Object toCFML(char value) {
		return new String(new char[] { value });
	}

	public static Object toCFML(double value) {
		return Caster.toDouble(value);
	}

	public static Object toCFML(float value) {
		return Caster.toDouble(value);
	}

	public static Object toCFML(int value) {
		return Caster.toDouble(value);
	}

	public static Object toCFML(long value) {
		return Caster.toDouble(value);
	}

	public static Object toCFML(short value) {
		return Caster.toDouble(value);
	}

	public static Object toCFML(Object value) {
		try {
			return _toCFML(value);
		}
		catch (PageException e) {
			return value;
		}
	}

	public static Object _toCFML(Object value) throws PageException {
		if (value instanceof Date || value instanceof Calendar) {// do not change to caster.isDate
			return Caster.toDate(value, null);
		}
		if (value instanceof Object[]) {
			Object[] arr = (Object[]) value;
			if (!ArrayUtil.isEmpty(arr)) {
				boolean allTheSame = true;
				// byte
				if (arr[0] instanceof Byte) {
					for (int i = 1; i < arr.length; i++) {
						if (!(arr[i] instanceof Byte)) {
							allTheSame = false;
							break;
						}
					}
					if (allTheSame) {
						byte[] bytes = new byte[arr.length];
						for (int i = 0; i < arr.length; i++) {
							bytes[i] = Caster.toByteValue(arr[i]);
						}
						return bytes;
					}
				}
			}
		}
		if (value instanceof Byte[]) {
			Byte[] arr = (Byte[]) value;
			if (!ArrayUtil.isEmpty(arr)) {
				byte[] bytes = new byte[arr.length];
				for (int i = 0; i < arr.length; i++) {
					bytes[i] = arr[i].byteValue();
				}
				return bytes;
			}
		}
		if (value instanceof byte[]) {
			return value;
		}
		if (!(value instanceof Collection)) {
			if (Decision.isArray(value)) {
				Array a = Caster.toArray(value);
				int len = a.size();
				Object o;
				for (int i = 1; i <= len; i++) {
					o = a.get(i, null);
					if (o != null) a.setEL(i, toCFML(o));
				}
				return a;
			}
			if (value instanceof Map) {
				Struct sct = new StructImpl();
				Iterator it = ((Map) value).entrySet().iterator();
				Map.Entry entry;
				while (it.hasNext()) {
					entry = (Entry) it.next();
					sct.setEL(Caster.toString(entry.getKey()), toCFML(entry.getValue()));
				}
				return sct;

				// return StructUtil.copyToStruct((Map)value);
			}
			if (Decision.isQuery(value)) {
				Query q = Caster.toQuery(value);
				int recorcount = q.getRecordcount();
				String[] strColumns = q.getColumns();

				QueryColumn col;
				int row;
				for (int i = 0; i < strColumns.length; i++) {
					col = q.getColumn(strColumns[i]);
					for (row = 1; row <= recorcount; row++) {
						col.set(row, toCFML(col.get(row, null)));
					}
				}
				return q;
			}
		}
		return value;
	}

}