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
package lucee.transformer.bytecode.util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;

import org.objectweb.asm.Type;

import lucee.commons.digest.HashUtil;
import lucee.commons.io.IOUtil;
import lucee.commons.io.SystemUtil;
import lucee.commons.io.res.Resource;
import lucee.commons.io.res.util.ResourceUtil;
import lucee.commons.lang.DirectoryProvider;
import lucee.commons.lang.ExceptionUtil;
import lucee.commons.lang.ExtendableClassLoader;
import lucee.commons.lang.PhysicalClassLoader;
import lucee.commons.lang.PhysicalClassLoaderFactory;
import lucee.commons.lang.StringUtil;
import lucee.loader.engine.CFMLEngine;
import lucee.loader.engine.CFMLEngineFactory;
import lucee.runtime.Component;
import lucee.runtime.ComponentImpl;
import lucee.runtime.PageContext;
import lucee.runtime.PageContextImpl;
import lucee.runtime.config.ConfigWeb;
import lucee.runtime.exp.PageException;
import lucee.runtime.java.JavaProxy;
import lucee.runtime.java.ComponentProxy;

import lucee.runtime.java.JavaSuperUtil;
import lucee.runtime.op.Caster;
import lucee.runtime.op.JavaProxyUtilImpl;
import lucee.runtime.osgi.OSGi;
import lucee.runtime.type.UDF;
import lucee.runtime.util.JavaProxyUtil;

/**
 * creates a Java Proxy for components, so you can use componets as java classes following a certain
 * interface or class
 */
public final class JavaProxyFactory {

	// !!! for every change in terfaces this version need to be updated TODO generate automatically
	private static final int VERSION = 6;

	static final String UDF_NAME = "L" + Types.UDF.getInternalName() + ";";
	static final String COMPONENT_NAME = "L" + Types.COMPONENT.getInternalName() + ";";
	static final String CONFIG_WEB_NAME = "L" + Types.CONFIG_WEB.getInternalName() + ";";

	// private static final Type JAVA_PROXY = Type.getType(JavaProxy.class);
	static final Type JAVA_PROXY = Type.getType(JavaProxy.class);

	static final Type CFML_ENGINE_FACTORY = Type.getType(CFMLEngineFactory.class);
	static final Type CFML_ENGINE = Type.getType(CFMLEngine.class);
	static final Type JAVA_PROXY_UTIL = Type.getType(JavaProxyUtil.class);
	static final Type JAVA_PROXY_UTIL_IMPL = Type.getType(JavaProxyUtilImpl.class);

	static final Type JAVA_SUPER_UTIL = Type.getType(JavaSuperUtil.class);
	static final org.objectweb.asm.commons.Method JAVA_SUPER_UTIL_CALL = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.PAGE_CONTEXT, Types.COMPONENT, Type.getType(Object.class), Types.COLLECTION_KEY, Types.OBJECT_ARRAY, Type.getType(int.class) });
	static final org.objectweb.asm.commons.Method JAVA_SUPER_UTIL_CALL_STR = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.PAGE_CONTEXT, Types.COMPONENT, Type.getType(Object.class), Types.STRING, Types.OBJECT_ARRAY });

	static final org.objectweb.asm.commons.Method JAVA_SUPER_UTIL_CALL_KEY = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.PAGE_CONTEXT, Types.COMPONENT, Type.getType(Object.class), Types.COLLECTION_KEY, Types.OBJECT_ARRAY });

	static final org.objectweb.asm.commons.Method CALL_UDF = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.UDF, Types.STRING, Types.OBJECT_ARRAY });
	static final org.objectweb.asm.commons.Method CALL_UDF_RTN = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.UDF, Types.STRING, Types.CLASS, Types.OBJECT_ARRAY });

	static final org.objectweb.asm.commons.Method CALL_CFC_DECLARED = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.COMPONENT, Types.STRING, Types.CLASS, Types.CLASS_ARRAY, Types.OBJECT_ARRAY });

	static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_CFC_0 = new org.objectweb.asm.commons.Method("<init>", Types.VOID, new Type[] {});

	static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_CFC_ARGS = new org.objectweb.asm.commons.Method("<init>", Types.VOID,
			new Type[] { Types.CONFIG_WEB, Types.COMPONENT, Types.OBJECT_ARRAY, Type.getType(int.class) });
	static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_UDF = new org.objectweb.asm.commons.Method("<init>", Types.VOID,
			new Type[] { Types.CONFIG_WEB, Types.UDF });

	static final org.objectweb.asm.commons.Method SUPER_CONSTRUCTOR = new org.objectweb.asm.commons.Method("<init>", Types.VOID, new Type[] {});

	static final org.objectweb.asm.commons.Method TO_BOOLEAN = new org.objectweb.asm.commons.Method("toBoolean", Types.BOOLEAN_VALUE, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_FLOAT = new org.objectweb.asm.commons.Method("toFloat", Types.FLOAT_VALUE, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_INT = new org.objectweb.asm.commons.Method("toInt", Types.INT_VALUE, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_DOUBLE = new org.objectweb.asm.commons.Method("toDouble", Types.DOUBLE_VALUE, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_LONG = new org.objectweb.asm.commons.Method("toLong", Types.LONG_VALUE, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_CHAR = new org.objectweb.asm.commons.Method("toChar", Types.CHAR, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_BYTE = new org.objectweb.asm.commons.Method("toByte", Types.BYTE_VALUE, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method TO_SHORT = new org.objectweb.asm.commons.Method("toShort", Types.SHORT, new Type[] { Types.OBJECT });

	static final org.objectweb.asm.commons.Method TO_STRING = new org.objectweb.asm.commons.Method("toString", Types.STRING, new Type[] { Types.OBJECT });
	static final org.objectweb.asm.commons.Method _BOOLEAN = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.BOOLEAN_VALUE });
	static final org.objectweb.asm.commons.Method _FLOAT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.FLOAT_VALUE });
	static final org.objectweb.asm.commons.Method _INT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.INT_VALUE });
	static final org.objectweb.asm.commons.Method _DOUBLE = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.DOUBLE_VALUE });
	static final org.objectweb.asm.commons.Method _LONG = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.LONG_VALUE });
	static final org.objectweb.asm.commons.Method _CHAR = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.CHAR });
	static final org.objectweb.asm.commons.Method _BYTE = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.BYTE_VALUE });
	static final org.objectweb.asm.commons.Method _SHORT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.SHORT });
	static final org.objectweb.asm.commons.Method _OBJECT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.OBJECT });

	static final org.objectweb.asm.commons.Method GET_INSTANCE = new org.objectweb.asm.commons.Method("getInstance", CFML_ENGINE, new Type[] {});
	static final org.objectweb.asm.commons.Method GET_THREAD_PAGECONTEXT = new org.objectweb.asm.commons.Method("getThreadPageContext", Types.PAGE_CONTEXT, new Type[] { Type.BOOLEAN_TYPE });
	static final org.objectweb.asm.commons.Method CREATE_PAGECONTEXT = new org.objectweb.asm.commons.Method("createPageContext", Types.PAGE_CONTEXT, new Type[] {});

	static final org.objectweb.asm.commons.Method GET_JAVA_PROXY = new org.objectweb.asm.commons.Method("getJavaProxy", JAVA_PROXY_UTIL, new Type[] {});
	static final org.objectweb.asm.commons.Method GET_CONFIG = new org.objectweb.asm.commons.Method("getConfig", Types.CONFIG_WEB, new Type[] {});
	static final org.objectweb.asm.commons.Method LOAD_COMPONENT = new org.objectweb.asm.commons.Method("loadComponent", Types.COMPONENT, new Type[] { Types.STRING });
	// static final org.objectweb.asm.commons.Method LOAD_INLINE = new
	// org.objectweb.asm.commons.Method("loadInline", Types.COMPONENT,new Type[] { Types.PAGE_CONTEXT,
	// Types.STRING, Types.STRING });

	static final org.objectweb.asm.commons.Method LOAD_INLINE = new org.objectweb.asm.commons.Method("loadInline", Types.COMPONENT,
			new Type[] { Types.STRING, Types.STRING });
	static final org.objectweb.asm.commons.Method TO_COMPONENT = new org.objectweb.asm.commons.Method("_toComponent", Types.COMPONENT, new Type[] {});

	public static Object createProxy(Object defaultValue, PageContext pc, UDF udf, Class interf) {
		try {
			return createProxy(pc, udf, interf);
		}
		catch (Exception e) {
			return defaultValue;
		}
	}

	public static Object createProxy(PageContext pc, UDF udf, Class interf) throws PageException, IOException {
		PageContextImpl pci = (PageContextImpl) pc;
		ClassLoader pcl = getRPCClassLoaderFromClass(pc, interf);
		if (pcl == null) pcl = pci.getRPCClassLoader();

		if (!interf.isInterface()) throw new IOException("definition [" + interf.getName() + "] is a class and not a interface");

		String className = createClassName("udf", null, ((DirectoryProvider) pcl).getDirectory(), Object.class, interf);

		Resource classFile = ((DirectoryProvider) pcl).getDirectory().getRealResource(className.concat(".class"));

		// check if already exists, if yes return
		if (classFile.exists()) {
			try {
				Object obj = newInstance(pcl, className, pc.getConfig(), udf);
				if (obj != null) return obj;
			}
			catch (Throwable t) {
				ExceptionUtil.rethrowIfNecessary(t);
			}
		}

		byte[] barr = ASMUtil.verify(JavaProxyClassBuilder.buildUdf(udf, interf, className));

		try {
			ResourceUtil.touch(classFile);
			IOUtil.copy(new ByteArrayInputStream(barr), classFile, true);

			Class<?> clazz = ((ExtendableClassLoader) pcl).loadClass(className, barr);
			return newInstance(clazz, pc.getConfig(), udf);
		}
		catch (Throwable t) {
			ExceptionUtil.rethrowIfNecessary(t);
			throw Caster.toPageException(t);
		}
	}

	public static Object createProxy(Object defaultValue, PageContext pc, Component cfc, Class extendz, Class... interfaces) {
		try {
			return createProxy(pc, cfc, extendz, interfaces);
		}
		catch (Exception e) {
			return defaultValue;
		}
	}

	public static Object createProxy(PageContext pc, final Component cfc, Class extendz, Class... interfaces) throws PageException, IOException {
		return createProxy(pc, cfc, extendz, interfaces, new Object[0]);
	}

	public static Object createProxy(PageContext pc, Component cfc, Class extendz, Class[] interfaces, Object[] args) throws PageException, IOException {
		if (cfc instanceof ComponentProxy) cfc = ((ComponentProxy) cfc).getComponent();
		ClassLoader cl = getRPCClassLoaderFromClasses(pc, extendz, interfaces);
		if (cl == null) cl = ((PageContextImpl) pc).getRPCClassLoader();
		DirectoryProvider dp = (DirectoryProvider) cl;

		if (extendz == null) extendz = Object.class;
		if (extendz != Object.class) {
			if (extendz.isInterface()) throw new IOException("definition [" + extendz.getName() + "] is an interface and cannot be a superclass");
			// the generated proxy is a subclass, so protected super ctors are legal bytecode too
			if (JavaSuperUtil.superCtorCandidates(extendz).length == 0)
				throw new IOException("definition [" + extendz.getName() + "] has no public or protected constructor");
		}

		// selection happens here (Java side): the generated ctor can't reference `this` or LDC
		// a Class constant before super() - it receives the chosen index as a plain int parameter
		int sel = 0;
		Object[] superArgs = args;
		if (extendz != Object.class) {
			JavaSuperUtil.SuperCtor selected = JavaSuperUtil.selectSuperCtor(extendz, args);
			if (selected == null) throw Caster.toPageException(JavaSuperUtil.noSuperCtorError(extendz, args.length));
			sel = selected.index;
			superArgs = selected.args;
		}

		if (interfaces == null) {
			interfaces = new Class[0];
		}
		else {
			for (int i = 0; i < interfaces.length; i++) {
				if (!interfaces[i].isInterface()) throw new IOException("definition [" + interfaces[i].getName() + "] is a class and not an interface");
			}
		}

		String className = createClassName("cfc", cfc, dp.getDirectory(), extendz, interfaces);
		String classPath = className.replace('.', '/');
		Resource classFile = dp.getDirectory().getRealResource(classPath.concat(".class"));
		if (classFile.exists()) {
			try {
				Object obj = newInstance(cl, className, pc.getConfig(), cfc, superArgs, sel);
				if (obj != null) return obj;
			}
			catch (Throwable t) {
				ExceptionUtil.rethrowIfNecessary(t);
				classFile.delete();
			}
		}
		synchronized (SystemUtil.createToken("JavaProxyFactory.createProxy", className)) {
			if (!classFile.exists()) {
				byte[] barr = ASMUtil.verify(new JavaProxyClassBuilder(cfc, extendz, interfaces, cl, className).build());
				try {
					ResourceUtil.touch(classFile);
					IOUtil.copy(new ByteArrayInputStream(barr), classFile, true);
					Class<?> clazz = ((ExtendableClassLoader) cl).loadClass(className, barr);
					return newInstance(clazz, pc.getConfig(), cfc, superArgs, sel);
				}
				catch (Exception e) {
					throw Caster.toPageException(e);
				}
			}
			try {
				return newInstance(cl, className, pc.getConfig(), cfc, superArgs, sel);
			}
			catch (Exception e) {
				throw Caster.toPageException(e);
			}
		}
	}

	private static ClassLoader getRPCClassLoaderFromClasses(PageContext pc, Class extendz, Class... interfaces) throws IOException {
		// extends and implement need to come from the same parent classloader
		ClassLoader pcl = null;
		if (extendz != null) {
			pcl = getRPCClassLoaderFromClass(pc, extendz);
			if (pcl != null) return pcl;
		}
		if (interfaces != null) {
			for (Class cls: interfaces) {
				pcl = getRPCClassLoaderFromClass(pc, cls);
				if (pcl != null) return pcl;
			}
		}
		return null;
	}

	public static ClassLoader getRPCClassLoaderFromClass(PageContext pc, Class clazz) throws IOException {
		ClassLoader cl = clazz.getClassLoader();
		if (cl != null) {
			if (cl instanceof PhysicalClassLoader) {
				return cl;
			}
			else if (OSGi.get().getId(cl) != null) {
				return PhysicalClassLoaderFactory.getRPCClassLoader(pc.getConfig(), cl, false);
			}
		}
		return null;
	}

	private static Object newInstance(ClassLoader cl, String className, ConfigWeb config, UDF udf) throws IllegalArgumentException, InstantiationException, IllegalAccessException,
			InvocationTargetException, SecurityException, NoSuchMethodException, ClassNotFoundException {
		return newInstance(cl.loadClass(className), config, udf);
	}

	private static Object newInstance(Class<?> _clazz, ConfigWeb config, UDF udf)
			throws IllegalArgumentException, InstantiationException, IllegalAccessException, InvocationTargetException, SecurityException, NoSuchMethodException {
		Constructor<?> constr = _clazz.getConstructor(new Class[] { ConfigWeb.class, UDF.class });
		return constr.newInstance(new Object[] { config, udf });
	}

	private static Object newInstance(ClassLoader cl, String className, ConfigWeb config, Component cfc, Object[] args, int sel) throws IllegalArgumentException, InstantiationException,
			IllegalAccessException, InvocationTargetException, SecurityException, NoSuchMethodException, ClassNotFoundException {
		return newInstance(cl.loadClass(className), config, cfc, args, sel);
	}

	private static Object newInstance(Class<?> _clazz, ConfigWeb config, Component cfc, Object[] args, int sel)
			throws IllegalArgumentException, InstantiationException, IllegalAccessException, InvocationTargetException, SecurityException, NoSuchMethodException {
		Constructor<?> constr = _clazz.getConstructor(new Class[] { ConfigWeb.class, Component.class, Object[].class, int.class });
		return constr.newInstance(new Object[] { config, cfc, args, sel });
	}

	private static String createClassName(String appendix, Component cfc, Resource resource, Class extendz, Class... interfaces) {
		if (extendz == null) extendz = Object.class;

		StringBuilder sb = new StringBuilder(extendz.getName());
		if (interfaces != null && interfaces.length > 0) {
			sb.append(';');
			String[] arr = new String[interfaces.length];
			for (int i = 0; i < interfaces.length; i++) {
				arr[i] = interfaces[i].getName();
			}
			Arrays.sort(arr);
			sb.append(lucee.runtime.type.util.ListUtil.arrayToList(arr, ";"));
		}
		sb.append(appendix).append(';').append(VERSION);
		StringBuilder name = new StringBuilder().append(appendix.charAt(0)).append(HashUtil.create64BitHashAsString(sb.toString(), Character.MAX_RADIX).toLowerCase());
		if (cfc != null && !StringUtil.isEmpty(cfc.getAbsName())) {
			name.append('.').append(cfc.getAbsName());
			String sub = ((ComponentImpl) cfc).getSubName();
			if (!StringUtil.isEmpty(sub)) {
				name.append('$').append(sub);
			}
		}
		return name.toString();
	}
}
