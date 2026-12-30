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
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;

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
import lucee.runtime.reflection.Reflector;
import lucee.runtime.type.FunctionArgument;
import lucee.runtime.type.KeyImpl;
import lucee.runtime.component.Member;
import lucee.runtime.type.UDF;
import lucee.runtime.util.JavaProxyUtil;
import lucee.transformer.bytecode.visitor.ArrayVisitor;

/**
 * creates a Java Proxy for components, so you can use componets as java classes following a certain
 * interface or class
 */
public final class JavaProxyFactory {

	// !!! for every change in terfaces this version need to be updated TODO generate automatically
	private static final int VERSION = 6;

	private static final short TYPE_CFC = 1;
	private static final short TYPE_UDF = 2;

	private static final String UDF_NAME = "L" + Types.UDF.getInternalName() + ";";
	private static final String COMPONENT_NAME = "L" + Types.COMPONENT.getInternalName() + ";";
	private static final String CONFIG_WEB_NAME = "L" + Types.CONFIG_WEB.getInternalName() + ";";

	// private static final Type JAVA_PROXY = Type.getType(JavaProxy.class);
	private static final Type JAVA_PROXY = Type.getType(JavaProxy.class);

	private static final Type CFML_ENGINE_FACTORY = Type.getType(CFMLEngineFactory.class);
	private static final Type CFML_ENGINE = Type.getType(CFMLEngine.class);
	private static final Type JAVA_PROXY_UTIL = Type.getType(JavaProxyUtil.class);
	private static final Type JAVA_PROXY_UTIL_IMPL = Type.getType(JavaProxyUtilImpl.class);

	private static final Type JAVA_SUPER_UTIL = Type.getType(JavaSuperUtil.class);
	private static final org.objectweb.asm.commons.Method JAVA_SUPER_UTIL_CALL = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.PAGE_CONTEXT, Types.COMPONENT, Type.getType(Object.class), Types.COLLECTION_KEY, Types.OBJECT_ARRAY, Type.getType(int.class) });
	private static final org.objectweb.asm.commons.Method JAVA_SUPER_UTIL_CALL_STR = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.PAGE_CONTEXT, Types.COMPONENT, Type.getType(Object.class), Types.STRING, Types.OBJECT_ARRAY });

	private static final org.objectweb.asm.commons.Method JAVA_SUPER_UTIL_CALL_KEY = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.PAGE_CONTEXT, Types.COMPONENT, Type.getType(Object.class), Types.COLLECTION_KEY, Types.OBJECT_ARRAY });




	private static final org.objectweb.asm.commons.Method CALL_UDF = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.UDF, Types.STRING, Types.OBJECT_ARRAY });
	// JavaProxy.call() overloads that also convert the result to the declared return type
	private static final org.objectweb.asm.commons.Method CALL_CFC_RTN = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.COMPONENT, Types.STRING, Types.CLASS, Types.OBJECT_ARRAY });
	private static final org.objectweb.asm.commons.Method CALL_UDF_RTN = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.UDF, Types.STRING, Types.CLASS, Types.OBJECT_ARRAY });

	private static final org.objectweb.asm.commons.Method CALL_CFC_DECLARED = new org.objectweb.asm.commons.Method("call", Types.OBJECT,
			new Type[] { Types.CONFIG_WEB, Types.COMPONENT, Types.STRING, Types.CLASS, Types.CLASS_ARRAY, Types.OBJECT_ARRAY });

	private static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_CFC_0 = new org.objectweb.asm.commons.Method("<init>", Types.VOID, new Type[] {});
	private static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_CFC_2 = new org.objectweb.asm.commons.Method("<init>", Types.VOID,
			new Type[] { Types.CONFIG_WEB, Types.COMPONENT });

	private static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_CFC_ARGS = new org.objectweb.asm.commons.Method("<init>", Types.VOID,
			new Type[] { Types.CONFIG_WEB, Types.COMPONENT, Types.OBJECT_ARRAY, Type.getType(int.class) });
	private static final org.objectweb.asm.commons.Method CONSTRUCTOR_CONFIG_UDF = new org.objectweb.asm.commons.Method("<init>", Types.VOID,
			new Type[] { Types.CONFIG_WEB, Types.UDF });

	private static final org.objectweb.asm.commons.Method SUPER_CONSTRUCTOR = new org.objectweb.asm.commons.Method("<init>", Types.VOID, new Type[] {});

	private static final org.objectweb.asm.commons.Method TO_BOOLEAN = new org.objectweb.asm.commons.Method("toBoolean", Types.BOOLEAN_VALUE, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_FLOAT = new org.objectweb.asm.commons.Method("toFloat", Types.FLOAT_VALUE, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_INT = new org.objectweb.asm.commons.Method("toInt", Types.INT_VALUE, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_DOUBLE = new org.objectweb.asm.commons.Method("toDouble", Types.DOUBLE_VALUE, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_LONG = new org.objectweb.asm.commons.Method("toLong", Types.LONG_VALUE, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_CHAR = new org.objectweb.asm.commons.Method("toChar", Types.CHAR, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_BYTE = new org.objectweb.asm.commons.Method("toByte", Types.BYTE_VALUE, new Type[] { Types.OBJECT });
	private static final org.objectweb.asm.commons.Method TO_SHORT = new org.objectweb.asm.commons.Method("toShort", Types.SHORT, new Type[] { Types.OBJECT });

	private static final org.objectweb.asm.commons.Method TO_STRING = new org.objectweb.asm.commons.Method("toString", Types.STRING, new Type[] { Types.OBJECT });

	private static final org.objectweb.asm.commons.Method TO_ = new org.objectweb.asm.commons.Method("to", Types.OBJECT, new Type[] { Types.OBJECT, Types.CLASS });

	private static final org.objectweb.asm.commons.Method _BOOLEAN = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.BOOLEAN_VALUE });
	private static final org.objectweb.asm.commons.Method _FLOAT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.FLOAT_VALUE });
	private static final org.objectweb.asm.commons.Method _INT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.INT_VALUE });
	private static final org.objectweb.asm.commons.Method _DOUBLE = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.DOUBLE_VALUE });
	private static final org.objectweb.asm.commons.Method _LONG = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.LONG_VALUE });
	private static final org.objectweb.asm.commons.Method _CHAR = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.CHAR });
	private static final org.objectweb.asm.commons.Method _BYTE = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.BYTE_VALUE });
	private static final org.objectweb.asm.commons.Method _SHORT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.SHORT });
	private static final org.objectweb.asm.commons.Method _OBJECT = new org.objectweb.asm.commons.Method("toCFML", Types.OBJECT, new Type[] { Types.OBJECT });

	private static final org.objectweb.asm.commons.Method GET_INSTANCE = new org.objectweb.asm.commons.Method("getInstance", CFML_ENGINE, new Type[] {});
	private static final org.objectweb.asm.commons.Method GET_THREAD_CONFIG = new org.objectweb.asm.commons.Method("getThreadConfig", Types.CONFIG, new Type[] {});
	private static final org.objectweb.asm.commons.Method GET_THREAD_PAGECONTEXT = new org.objectweb.asm.commons.Method("getThreadPageContext", Types.PAGE_CONTEXT, new Type[] {});
	private static final org.objectweb.asm.commons.Method CREATE_PAGECONTEXT = new org.objectweb.asm.commons.Method("createPageContext", Types.PAGE_CONTEXT, new Type[] {});

	private static final org.objectweb.asm.commons.Method GET_JAVA_PROXY = new org.objectweb.asm.commons.Method("getJavaProxy", JAVA_PROXY_UTIL, new Type[] {});
	private static final org.objectweb.asm.commons.Method GET_CONFIG = new org.objectweb.asm.commons.Method("getConfig", Types.CONFIG_WEB, new Type[] {});
	private static final org.objectweb.asm.commons.Method GET = new org.objectweb.asm.commons.Method("get", Types.PAGE_CONTEXT, new Type[] {});
	private static final org.objectweb.asm.commons.Method LOAD_COMPONENT = new org.objectweb.asm.commons.Method("loadComponent", Types.COMPONENT, new Type[] { Types.STRING });
	// private static final org.objectweb.asm.commons.Method LOAD_INLINE = new
	// org.objectweb.asm.commons.Method("loadInline", Types.COMPONENT,new Type[] { Types.PAGE_CONTEXT,
	// Types.STRING, Types.STRING });

	private static final org.objectweb.asm.commons.Method LOAD_INLINE = new org.objectweb.asm.commons.Method("loadInline", Types.COMPONENT,
			new Type[] { Types.STRING, Types.STRING });
	private static final org.objectweb.asm.commons.Method TO_COMPONENT = new org.objectweb.asm.commons.Method("_toComponent", Types.COMPONENT, new Type[] {});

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

		Type typeExtends = Types.OBJECT;
		Type typeInterface = Type.getType(interf);
		String strInterface = typeInterface.getInternalName();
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

		ClassWriter cw = ASMUtil.getClassWriter();

		cw.visit(ASMUtil.getJavaVersionForBytecodeGeneration(), Opcodes.ACC_PUBLIC, className, null, typeExtends.getInternalName(), new String[] { strInterface });

		// field Component
		FieldVisitor _fv = cw.visitField(Opcodes.ACC_PRIVATE, "udf", UDF_NAME, null, null);
		_fv.visitEnd();
		_fv = cw.visitField(Opcodes.ACC_PRIVATE, "config", CONFIG_WEB_NAME, null, null);
		_fv.visitEnd();

		// Constructor
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_UDF, null, null, cw);
		Label begin = new Label();
		adapter.visitLabel(begin);
		adapter.loadThis();
		adapter.invokeConstructor(Types.OBJECT, SUPER_CONSTRUCTOR);

		// adapter.putField(JAVA_PROXY, arg1, arg2)
		adapter.visitVarInsn(Opcodes.ALOAD, 0);
		adapter.visitVarInsn(Opcodes.ALOAD, 1);
		adapter.visitFieldInsn(Opcodes.PUTFIELD, className, "config", CONFIG_WEB_NAME);

		adapter.visitVarInsn(Opcodes.ALOAD, 0);
		adapter.visitVarInsn(Opcodes.ALOAD, 2);
		adapter.visitFieldInsn(Opcodes.PUTFIELD, className, "udf", UDF_NAME);

		adapter.visitInsn(Opcodes.RETURN);
		Label end = new Label();
		adapter.visitLabel(end);
		adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1);
		adapter.visitLocalVariable("udf", UDF_NAME, null, begin, end, 2);

		// adapter.returnValue();
		adapter.endMethod();

		// create methods
		Set<Class> cDone = new HashSet<Class>();
		Map<String, Class> mDone = new HashMap<String, Class>();
		_createProxy(cw, cDone, mDone, udf, interf, className);
		cw.visitEnd();

		// create class file
		byte[] barr = ASMUtil.verify(cw.toByteArray());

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
		PageContextImpl pci = (PageContextImpl) pc;
		DirectoryProvider dp;
		ClassLoader cl = getRPCClassLoaderFromClasses(pc, extendz, interfaces);
		if (cl == null) {
			cl = pci.getRPCClassLoader();
		}
		dp = (DirectoryProvider) cl;

		boolean hasTemplates = false;
		if (extendz == null) extendz = Object.class;
		else hasTemplates = true;
		boolean hasNoArgSuper = true;

		if (extendz != Object.class) {
			if (extendz.isInterface()) throw new IOException("definition [" + extendz.getName() + "] is an interface and cannot be a superclass");
			// the generated proxy is a subclass, so protected super ctors are legal bytecode too
			Constructor<?>[] superCtors = JavaSuperUtil.superCtorCandidates(extendz);
			if (superCtors.length == 0) throw new IOException("definition [" + extendz.getName() + "] has no public or protected constructor");
			hasNoArgSuper = false;
			for (Constructor<?> c: superCtors) {
				if (c.getParameterTypes().length == 0) {
					hasNoArgSuper = true;
					break;
				}
			}
		}

		// selection happens here (Java side): the generated ctor can't reference `this` or LDC
		// a Class constant before super() — it receives the chosen index as a plain int parameter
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
		if (!hasTemplates && interfaces.length > 0) hasTemplates = true;

		Type typeExtends = Type.getType(extendz);

		List<Class<?>> bridgeInterfaces = superBridgeInterfaces(cfc, cl, interfaces, extendz);
		String[] strInterfaces;
		{
			Type[] typeInterfaces = ASMUtil.toTypes(interfaces);
			Type cp = Type.getType(ComponentProxy.class);
			strInterfaces = new String[typeInterfaces.length + 2 + bridgeInterfaces.size()];
			for (int i = 0; i < typeInterfaces.length; i++) {
				strInterfaces[i] = typeInterfaces[i].getInternalName();
			}
			int off = typeInterfaces.length;
			strInterfaces[off] = cp.getInternalName();
			strInterfaces[off + 1] = "java/io/Serializable";
			for (int i = 0; i < bridgeInterfaces.size(); i++) {
				strInterfaces[off + 2 + i] = Type.getInternalName(bridgeInterfaces.get(i));
			}
		}

		String className = createClassName("cfc", cfc, dp.getDirectory(), extendz, interfaces);
		String classPath = className.replace('.', '/'); // Ensure classPath is using slashes
		Resource classFile = dp.getDirectory().getRealResource(classPath.concat(".class"));
		if (classFile.exists()) {
			// we already have it in store
			try {
				Object obj = newInstance(cl, className, pc.getConfig(), cfc, superArgs, sel);
				if (obj != null) return obj;
			}
			catch (Throwable t) {
				ExceptionUtil.rethrowIfNecessary(t);
				classFile.delete();
			}
		}
		// when we get here, it not exist (anymore)
		synchronized (SystemUtil.createToken("JavaProxyFactory.createProxy", className)) {
			// we need to check again if it exist in the lock
			if (!classFile.exists()) {
				ClassWriter cw = ASMUtil.getClassWriter();
				cw.visit(ASMUtil.getJavaVersionForBytecodeGeneration(), Opcodes.ACC_PUBLIC, classPath, null, typeExtends.getInternalName(), strInterfaces);

				// field Component
				FieldVisitor _fv = cw.visitField(Opcodes.ACC_PUBLIC, "cfc", COMPONENT_NAME, null, null);
				_fv.visitEnd();
				_fv = cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_TRANSIENT, "config", CONFIG_WEB_NAME, null, null);
				_fv.visitEnd();


				// ComponentProxy.getComponent(): unwrap back to the inner component
				{
					org.objectweb.asm.commons.Method gm = new org.objectweb.asm.commons.Method("getComponent", Type.getType(Component.class), new Type[0]);
					GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, gm, null, null, cw);
					adapter.loadThis();
					adapter.visitFieldInsn(Opcodes.GETFIELD, classPath, "cfc", COMPONENT_NAME);
					adapter.returnValue();
					adapter.endMethod();
				}
				// Descriptor for local variables
				String descriptor = 'L' + classPath + ';';

				// CFMLEngineFactory.getInstance().createPageContext(null, null, null, null, null, null, null, null,
				// null, -1, true);

				// 0-arg and 2-arg ctors exist only when the base has a no-arg super(): without
				// one, super() wouldn't verify and the whole class would fail to load
				if (hasNoArgSuper) {
				// Constructor with 0 arguments
				{
					GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_CFC_0, null, null, cw);
					Label begin = new Label();
					Label end = new Label();

					adapter.visitLabel(begin);

					adapter.loadThis();
					adapter.invokeConstructor(typeExtends, SUPER_CONSTRUCTOR);

					// The thread's PageContext when there is one, a dummy only when there
					// is none — the wrapper shares the caller's page context instead of
					// building a fresh one per instance
					adapter.invokeStatic(Type.getType(CFMLEngineFactory.class), new org.objectweb.asm.commons.Method("getInstance", Type.getType(CFMLEngine.class), new Type[] {}));
					adapter.visitInsn(Opcodes.ICONST_0); // cloneParentIfNotExist=false — null when the thread has none
					adapter.invokeInterface(Type.getType(CFMLEngine.class), new org.objectweb.asm.commons.Method("getThreadPageContext", Types.PAGE_CONTEXT, new Type[] { Type.BOOLEAN_TYPE }));
					adapter.visitVarInsn(Opcodes.ASTORE, 1); // Store the PageContext in a local variable (index 1)
					Label havePc = new Label();
					adapter.visitVarInsn(Opcodes.ALOAD, 1);
					adapter.visitJumpInsn(Opcodes.IFNONNULL, havePc);
					adapter.invokeStatic(Types.PAGE_CONTEXT_UTIL, CREATE_PAGECONTEXT);
					adapter.visitVarInsn(Opcodes.ASTORE, 1);
					adapter.visitLabel(havePc);

					// this.config = pc.getConfig();
					adapter.loadThis(); // Load 'this' onto the stack
					adapter.visitVarInsn(Opcodes.ALOAD, 1); // Load the PageContext (local variable 1)
					adapter.invokeVirtual(Types.PAGE_CONTEXT, GET_CONFIG); // Call getConfig() on PageContext
					adapter.visitFieldInsn(Opcodes.PUTFIELD, classPath, "config", CONFIG_WEB_NAME); // this.config = <result>

					{
						String sub = ((ComponentImpl) cfc).getSubName();

						if (!StringUtil.isEmpty(sub)) {
							// inline
							if (((ComponentImpl) cfc).getInline()) {
								adapter.loadThis(); // Load 'this' onto the stack
								adapter.visitVarInsn(Opcodes.ALOAD, 1); // Load the PageContext (local variable 1)
								adapter.push((((ComponentImpl) cfc).getPageSource().getRealpathWithVirtual()));
								adapter.push(sub);
								adapter.invokeVirtual(Types.PAGE_CONTEXT, LOAD_INLINE);

							}
							// sub
							else {
								// this.cfc = pc.loadComponent("quartz.CFMJob");
								adapter.loadThis(); // Load 'this' onto the stack
								adapter.visitVarInsn(Opcodes.ALOAD, 1); // Load the PageContext (local variable 1)
								adapter.push(cfc.getAbsName() + "$" + sub);
								adapter.invokeVirtual(Types.PAGE_CONTEXT, LOAD_COMPONENT);
							}
						}
						else {
							// this.cfc = pc.loadComponent("quartz.CFMJob");
							adapter.loadThis(); // Load 'this' onto the stack
							adapter.visitVarInsn(Opcodes.ALOAD, 1); // Load the PageContext (local variable 1)
							adapter.push(cfc.getAbsName());
							adapter.invokeVirtual(Types.PAGE_CONTEXT, LOAD_COMPONENT);
						}
					}

					adapter.visitFieldInsn(Opcodes.PUTFIELD, classPath, "cfc", COMPONENT_NAME);

					// Bind this proxy as the inner's view before init runs, so base calls
					// from init land on the instance the caller ends up holding
					adapter.loadThis();
					adapter.visitFieldInsn(Opcodes.GETFIELD, classPath, "cfc", COMPONENT_NAME);
					adapter.visitTypeInsn(Opcodes.CHECKCAST, Type.getType(ComponentImpl.class).getInternalName());
					adapter.visitVarInsn(Opcodes.ALOAD, 0);
					adapter.invokeVirtual(Type.getType(ComponentImpl.class), new org.objectweb.asm.commons.Method("setJavaProxy", Types.VOID, new Type[] { Types.OBJECT }));

					// Run the CFML init once when it can be called with no args — the
					// java-factory path (ClassUtil.loadInstance on the proxy class). An
					// init with params lacking defaults belongs to the factory (it calls
					// init with its args), so running it here too would double-init
					adapter.visitVarInsn(Opcodes.ALOAD, 1);
					adapter.loadThis();
					adapter.visitFieldInsn(Opcodes.GETFIELD, classPath, "cfc", COMPONENT_NAME);
					adapter.invokeStatic(JAVA_SUPER_UTIL,
							new org.objectweb.asm.commons.Method("callNoArgInit", Types.VOID, new Type[] { Types.PAGE_CONTEXT, Type.getType(Component.class) }));

					// End label
					adapter.visitLabel(end);

					adapter.visitInsn(Opcodes.RETURN);
					adapter.visitLabel(end);
					adapter.visitLocalVariable("this", descriptor, null, begin, end, 0); // Correctly define 'this' as local variable 0
					adapter.visitLocalVariable("pc", ASMUtil.getDescriptor(Types.PAGE_CONTEXT), null, begin, end, 1); // Define 'pc' as local variable 1
					adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1); // Correctly define 'config' as local variable 1
					adapter.visitLocalVariable("cfc", COMPONENT_NAME, null, begin, end, 2); // Correctly define 'cfc' as local variable 2

					adapter.endMethod();
				}

				// Constructor with 2 arguments
				{
					GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_CFC_2, null, null, cw);
					Label begin = new Label();
					adapter.visitLabel(begin);
					adapter.loadThis();
					adapter.invokeConstructor(typeExtends, SUPER_CONSTRUCTOR);

					adapter.visitVarInsn(Opcodes.ALOAD, 0);
					adapter.visitVarInsn(Opcodes.ALOAD, 1);
					adapter.visitFieldInsn(Opcodes.PUTFIELD, classPath, "config", CONFIG_WEB_NAME);

					adapter.visitVarInsn(Opcodes.ALOAD, 0);
					adapter.visitVarInsn(Opcodes.ALOAD, 2);
					adapter.visitFieldInsn(Opcodes.PUTFIELD, classPath, "cfc", COMPONENT_NAME);

					adapter.visitInsn(Opcodes.RETURN);
					Label end = new Label();
					adapter.visitLabel(end);
					adapter.visitLocalVariable("this", descriptor, null, begin, end, 0); // Correctly define 'this' as local variable 0
					adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1); // Correctly define 'config' as local variable 1
					adapter.visitLocalVariable("cfc", COMPONENT_NAME, null, begin, end, 2); // Correctly define 'cfc' as local variable 2

					adapter.endMethod();
				}
				}

				// Constructor with args: super-ctor passthrough — the new-expression's args pick
				// the base constructor (scored best-guess, see JavaSuperUtil.selectSuperCtor)
				{
					Constructor<?>[] superCtors = JavaSuperUtil.superCtorCandidates(extendz);
					GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_CFC_ARGS, null, null, cw);
					Label begin = new Label();
					Label lThrow = new Label();
					adapter.visitLabel(begin);
					// sel arrives as a parameter — chosen Java-side in createProxy
					adapter.visitVarInsn(Opcodes.ILOAD, 4);
					adapter.visitJumpInsn(Opcodes.IFLT, lThrow);
					// one branch per candidate ctor, each with its own epilogue — no join point,
					// COMPUTE_FRAMES never has to merge different super(...) calls
					for (int k = 0; k < superCtors.length; k++) {
						Label lNext = new Label();
						adapter.visitVarInsn(Opcodes.ILOAD, 4);
						adapter.push(k);
						adapter.visitJumpInsn(Opcodes.IF_ICMPNE, lNext);
						// this goes first: invokespecial <init> wants [uninitializedThis, args...]
						adapter.loadThis();
						Class<?>[] pts = superCtors[k].getParameterTypes();
						boolean varargs = superCtors[k].isVarArgs();
						int fixed = varargs ? pts.length - 1 : pts.length;
						for (int i = 0; i < fixed; i++) {
							adapter.visitVarInsn(Opcodes.ALOAD, 3);
							adapter.push(i);
							adapter.visitInsn(Opcodes.AALOAD);
							if (pts[i].isPrimitive()) {
								adapter.visitTypeInsn(Opcodes.CHECKCAST, Type.getType(boxedClass(pts[i])).getInternalName());
								adapter.invokeVirtual(Type.getType(boxedClass(pts[i])),
											new org.objectweb.asm.commons.Method(unboxMethod(pts[i]), Type.getType(pts[i]), new Type[0]));
							}
							else adapter.visitTypeInsn(Opcodes.CHECKCAST, Type.getInternalName(pts[i]));
						}
						if (varargs) {
							// pack the trailing args into the last (array) parameter — counter in local 5
							Class<?> comp = pts[fixed].getComponentType();
							Type compType = Type.getType(comp);
							// anewarray wants the length on the stack first: args.length - fixed
							adapter.visitVarInsn(Opcodes.ALOAD, 3);
							adapter.visitInsn(Opcodes.ARRAYLENGTH);
							adapter.push(fixed);
							adapter.visitInsn(Opcodes.ISUB);
							adapter.visitTypeInsn(Opcodes.ANEWARRAY, compType.getInternalName());
							adapter.push(fixed);
							adapter.visitVarInsn(Opcodes.ISTORE, 5);
							Label lCond = new Label();
							Label lBody = new Label();
							adapter.visitJumpInsn(Opcodes.GOTO, lCond);
							adapter.visitLabel(lBody);
							adapter.visitInsn(Opcodes.DUP);
							// aaload pops index-then-arrayref; aastore wants [arrayref, index, value] —
							// push the index again after the load and swap it under the value
							adapter.visitVarInsn(Opcodes.ALOAD, 3);
							adapter.visitVarInsn(Opcodes.ILOAD, 5);
							adapter.visitInsn(Opcodes.AALOAD);
							if (comp.isPrimitive()) {
								adapter.visitTypeInsn(Opcodes.CHECKCAST, Type.getType(boxedClass(comp)).getInternalName());
								adapter.invokeVirtual(Type.getType(boxedClass(comp)),
											new org.objectweb.asm.commons.Method(unboxMethod(comp), Type.getType(comp), new Type[0]));
							}
							else adapter.visitTypeInsn(Opcodes.CHECKCAST, compType.getInternalName());
							adapter.visitVarInsn(Opcodes.ILOAD, 5);
							if (fixed > 0) {
								adapter.push(fixed);
								adapter.visitInsn(Opcodes.ISUB);
							}
							adapter.visitInsn(Opcodes.SWAP);
							adapter.visitInsn(Opcodes.AASTORE);
							adapter.visitVarInsn(Opcodes.ILOAD, 5);
							adapter.push(1);
							adapter.visitInsn(Opcodes.IADD);
							adapter.visitVarInsn(Opcodes.ISTORE, 5);
							adapter.visitLabel(lCond);
							adapter.visitVarInsn(Opcodes.ILOAD, 5);
							adapter.visitVarInsn(Opcodes.ALOAD, 3);
							adapter.visitInsn(Opcodes.ARRAYLENGTH);
							adapter.visitJumpInsn(Opcodes.IF_ICMPLT, lBody);
						}
						adapter.invokeConstructor(typeExtends, new org.objectweb.asm.commons.Method("<init>", Types.VOID, ASMUtil.toTypes(pts)));
						adapter.visitVarInsn(Opcodes.ALOAD, 0);
						adapter.visitVarInsn(Opcodes.ALOAD, 1);
						adapter.visitFieldInsn(Opcodes.PUTFIELD, classPath, "config", CONFIG_WEB_NAME);
						adapter.visitVarInsn(Opcodes.ALOAD, 0);
						adapter.visitVarInsn(Opcodes.ALOAD, 2);
						adapter.visitFieldInsn(Opcodes.PUTFIELD, classPath, "cfc", COMPONENT_NAME);
						// bind this proxy as the inner's view so base calls from init
						// (run by _CreateComponent after the wrap) land on the instance
						// CFML holds
						adapter.visitVarInsn(Opcodes.ALOAD, 0);
						adapter.visitFieldInsn(Opcodes.GETFIELD, classPath, "cfc", COMPONENT_NAME);
						adapter.visitTypeInsn(Opcodes.CHECKCAST, Type.getType(ComponentImpl.class).getInternalName());
						adapter.visitVarInsn(Opcodes.ALOAD, 0);
						adapter.invokeVirtual(Type.getType(ComponentImpl.class), new org.objectweb.asm.commons.Method("setJavaProxy", Types.VOID, new Type[] { Types.OBJECT }));
						adapter.visitInsn(Opcodes.RETURN);
						adapter.visitLabel(lNext);
					}
					// sel == -1 (no matching ctor) or out of range (impossible): clean error
					adapter.visitLabel(lThrow);
					adapter.visitTypeInsn(Opcodes.NEW, "java/lang/IllegalStateException");
					adapter.visitInsn(Opcodes.DUP);
					adapter.visitLdcInsn("no matching super constructor — factory guard should have caught this");
					adapter.invokeConstructor(Type.getType(IllegalStateException.class),
							new org.objectweb.asm.commons.Method("<init>", Types.VOID, new Type[] { Types.STRING }));
					adapter.visitInsn(Opcodes.ATHROW);
					Label end = new Label();
					adapter.visitLabel(end);
					adapter.visitLocalVariable("this", descriptor, null, begin, end, 0);
					adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1);
					adapter.visitLocalVariable("cfc", COMPONENT_NAME, null, begin, end, 2);
					adapter.visitLocalVariable("args", Type.getDescriptor(Object[].class), null, begin, end, 3);
					adapter.visitLocalVariable("sel", Type.getType(int.class).getDescriptor(), null, begin, end, 4);
					adapter.endMethod();
				}
				// readResolve: rebind the inner's javaProxy back-ref after Java deserialization
				{
					org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method("readResolve", Type.getType(Object.class), new Type[0]);
					GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PRIVATE, method, null, null, cw);
					adapter.loadThis();
					adapter.visitFieldInsn(Opcodes.GETFIELD, classPath, "cfc", COMPONENT_NAME);
					adapter.visitTypeInsn(Opcodes.CHECKCAST, Type.getInternalName(ComponentImpl.class));
					adapter.loadThis();
					adapter.invokeVirtual(Type.getType(ComponentImpl.class), new org.objectweb.asm.commons.Method("setJavaProxy", Types.VOID, new Type[] { Types.OBJECT }));
					adapter.loadThis();
					adapter.returnValue();
					adapter.endMethod();
				}



				// create toComponent
				{

					// Create a GeneratorAdapter for the toComponent method
					GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, TO_COMPONENT, null, null, cw);

					Label begin = new Label();
					adapter.visitLabel(begin);

					// Load 'this' onto the stack (for accessing the instance field)
					adapter.loadThis();

					// Get the value of 'cfc' field (ALoad 0, then getField)
					adapter.visitFieldInsn(Opcodes.GETFIELD, classPath, "cfc", Type.getDescriptor(Component.class));

					// Return the value (which is of type Component)
					adapter.returnValue();

					// Define the labels and local variables for debugging purposes
					Label end = new Label();
					adapter.visitLabel(end);
					adapter.visitLocalVariable("this", descriptor, null, begin, end, 0); // 'this' as local variable 0

					// Complete the method definition
					adapter.endMethod();
				}

				// create methods
				Set<Class> cDone = new HashSet<Class>();
				Map<String, Class> mDone = new HashMap<String, Class>();
				boolean javaSuper = cfc instanceof ComponentImpl && ((ComponentImpl) cfc).getJavaSuperClass() != null;
				// cfml-first only for java-extends wrappers: bridge the CFC's own members before the
				// interface delegates so a CFC function named after a base/Component method wins
				if (javaSuper) createProxyFromComponentInterface(cl, cw, cDone, mDone, cfc, classPath, interfaces);
				// extends-java: the base's own interfaces carry abstract methods the CFC serves by
				// name. Walk them too so a declared-signature delegate overrides them — else the
				// inherited abstract stays unimplemented and the base's template-method call
				// (AIEngineSupport.createSession calls the 6-arg) hits AbstractMethodError at invoke.
				// Before the CFC interfaces: the Component protocol loop would otherwise claim a
				// shared slot (AbstractList size() -> ComponentImpl.size()) ahead of the base contract.
				if (javaSuper) for (Class<?> iface: getBaseInterfaces(extendz)) {
					_createProxy(cw, cDone, mDone, cfc, iface, classPath);
				}

				// abstract methods declared on the base class hierarchy need a concrete slot too:
				// a CFML-side net is unreachable from Java until the proxy overrides the method
				if (javaSuper) createAbstractBaseStubs(cw, mDone, extendz, classPath);
				for (int i = 0; i < interfaces.length; i++) {
					_createProxy(cw, cDone, mDone, cfc, interfaces[i], classPath);
				}
				if (!javaSuper) createProxyFromComponentInterface(cl, cw, cDone, mDone, cfc, classPath, interfaces);

				// protected base methods get a public super-bridge: the generated proxy is a subclass,
				// so widening is legal bytecode and CFML's public-only member lookup can see them;
				// a CFC override already won via the cfml-first bridge (mDone)
				if (cfc instanceof ComponentImpl && ((ComponentImpl) cfc).hasDirectJavaContract()) createSuperBridges(cw, mDone, cfc, extendz, cl, interfaces);
				if (extendz != Object.class) createProtectedSuperBridges(cw, mDone, extendz, classPath);
				// }
				cw.visitEnd();

				// create class file
				byte[] barr = ASMUtil.verify(cw.toByteArray());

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

	private static void _createMethodDirect(ClassWriter cw, Map<String, Class> mDone, SimpleMethod src, String className) throws IOException {
		final Class<?>[] classArgs = src.getParameterClasses(Object.class);
		final Class<?> classRtn = src.getReturnClass(Object.class);

		String str = methodKey(src.getName(), classArgs, classRtn);
		if (mDone.get(str) != null) return;
		mDone.put(str, classRtn);
		Type[] typeArgs = ASMUtil.toTypes(classArgs);
		Type typeRtn = Type.getType(classRtn);

		org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method(src.getName(), typeRtn, typeArgs);
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL, method, null, null, cw);
		adapter.loadThis();
		adapter.visitFieldInsn(Opcodes.GETFIELD, className, "cfc", COMPONENT_NAME);
		for (int a = 0; a < typeArgs.length; a++) adapter.loadArg(a);
		adapter.invokeInterface(Type.getType(Component.class), method);
		adapter.returnValue();
		adapter.endMethod();
	}

	private static void _createMethodJavaSuper(ClassWriter cw, Map<String, Class> mDone, SimpleMethod src, String className, int variant) throws IOException {
		final Class<?>[] classArgs = src.getParameterClasses(Object.class);
		final Class<?> classRtn = src.getReturnClass(Object.class);

		String str = methodKey(src.getName(), classArgs, classRtn);
		if (mDone.get(str) != null) return;
		mDone.put(str, classRtn);
		Type[] typeArgs = ASMUtil.toTypes(classArgs);
		Type typeRtn = Type.getType(classRtn);

		org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method(src.getName(), typeRtn, typeArgs);
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL, method, null, null, cw);
		// Objects.call(PageContext,Key,Object[]) and Component.call(PageContext,String,Object[]) are the
		// 3-param shapes (variant 2/1); Component.call(PageContext,int,Key,Object[]) is the 4-param one
		if (variant > 0) {
			adapter.loadArg(0);
			adapter.visitVarInsn(Opcodes.ALOAD, 0);
			adapter.visitFieldInsn(Opcodes.GETFIELD, className, "cfc", COMPONENT_NAME);
			adapter.loadThis();
			adapter.loadArg(1);
			adapter.loadArg(2);
			adapter.invokeStatic(JAVA_SUPER_UTIL, variant == 1 ? JAVA_SUPER_UTIL_CALL_STR : JAVA_SUPER_UTIL_CALL_KEY);
		}
		else {
			adapter.loadArg(0);
			adapter.visitVarInsn(Opcodes.ALOAD, 0);
			adapter.visitFieldInsn(Opcodes.GETFIELD, className, "cfc", COMPONENT_NAME);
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

	private static List<Method> getBaseMethods(Class<?> base) {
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
		return list;
	}

	private static List<Class<?>> superBridgeInterfaces(Component cfc, ClassLoader cl, Class[] interfaces, Class<?> base) throws IOException {
		// INVOKESPECIAL on a default method requires its declaring interface to be a direct
		// superinterface of the generated class — inherited defaults (parent interfaces, the java
		// base's interfaces) are not, so add the ones a $super$ bridge targets
		List<Class<?>> out = new ArrayList<Class<?>>();
		Component cfci = cfc instanceof ComponentProxy ? ((ComponentProxy) cfc).getComponent() : cfc;
		if (!(cfci instanceof ComponentImpl) || !((ComponentImpl) cfci).hasDirectJavaContract()) return out;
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
	// cfml-first bridge skips them. Mirrors the loop's decisions — Component protocol delegates
	// stay out of the race (a CFC member named after a protocol method wins), statics are
	// skipped, and what the java base already provides concrete is skipped too: no delegate,
	// no claim.
	private static Set<String> claimedInterfaceKeys(Component cfc, Class[] interfaces) {
		Set<String> claimed = new HashSet<String>();
		List<Class> all = new ArrayList<Class>();
		if ( interfaces != null ) Collections.addAll( all, interfaces );
		Class<?> base = getJavaSuper( cfc );
		// extends-only wrapper: the base's interfaces are part of the contract too — claim their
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
		// and routes to the CFML member by name, converting to the declared return type — a
		// cfml-first bridge with a different return would dedup the declared method away
		// silently (AbstractMethodError at the first java-side call)
		Set<String> claimed = claimedInterfaceKeys(cfc, interfaces);

		ComponentImpl cfci = cfc instanceof ComponentImpl ? (ComponentImpl) cfc : (ComponentImpl) ((ComponentProxy) cfc).getComponent();
		List<SimpleMethod> methods = ComponentImpl.getSimpleMethods(cl, cfci, ComponentImpl.ACCESS_PUBLIC);

		if (methods != null) {
			for (SimpleMethod m: methods) {
				String nm = m.getName();
				// cfml-first: a base method the CFC explicitly defines is bridged with the base's
				// exact signature — the loose CFML function signature can never override it
				java.lang.reflect.Method baseOverride = findBaseOverride(cfc, nm, m.getParameterClasses().length);
				if (baseOverride != null) {
					// a final base method can't be overridden — fail loud naming the collision:
					// a silent skip leaves the CFML function dead (the real java one wins,
					// Thread.getName()) and a delegate would be a VerifyError at class load
					if (Modifier.isFinal(baseOverride.getModifiers()))
						throw new IOException("definition [" + getJavaSuper(cfc).getName() + "] has final method [" + nm + "/" + m.getParameterClasses().length + "] that the component cannot override — remove or rename the CFML function");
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
			// interface default resolves on the instance — a CFC delegate here would loop back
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
		final Class<?>[] classArgs = src.getParameterClasses(Object.class);
		final Class<?> classRtn = src.getReturnClass(Object.class);

		String str = methodKey(src.getName(), classArgs, classRtn);
		Class rtnClass = mDone.get(str);
		if (rtnClass != null) {
			// if (rtnClass != classRtn) throw new IOException("there is a conflict with method [" + str + "],
			// this method is declared more than once with different return types.");
			return;
		}
		mDone.put(str, classRtn);



		Type[] typeArgs = ASMUtil.toTypes(classArgs);
		Type typeRtn = Type.getType(classRtn);

		org.objectweb.asm.commons.Method method = new org.objectweb.asm.commons.Method(src.getName(), typeRtn, typeArgs);
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC + Opcodes.ACC_FINAL, method, null, null, cw);
		// BytecodeContext bc = new
		// BytecodeContext(statConstr,constr,null,null,keys,cw,className,adapter,method,writeLog);
		Label start = adapter.newLabel();
		adapter.visitLabel(start);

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
		adapter.visitVarInsn(Opcodes.ALOAD, 0);
		adapter.visitFieldInsn(Opcodes.GETFIELD, className, "config", CONFIG_WEB_NAME);

		// cfc (second argument)
		adapter.visitVarInsn(Opcodes.ALOAD, 0);
		if (type == TYPE_CFC) adapter.visitFieldInsn(Opcodes.GETFIELD, className, "cfc", COMPONENT_NAME);
		else adapter.visitFieldInsn(Opcodes.GETFIELD, className, "udf", UDF_NAME);

		// name (3th argument)
		adapter.push(src.getName());

		// declared return type
		if (type == TYPE_CFC) {
			// declared return type or null (raw CFML value)
			if (convertRtn) adapter.push(typeRtn);
			else adapter.visitInsn(Opcodes.ACONST_NULL);
			// declared throws: the whitelist for unwrapping a CFML throw to a java throwable
			Class<?>[] exceptions = src.getExceptionClasses();
			adapter.push(exceptions.length);
			adapter.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Class");
			for (int e = 0; e < exceptions.length; e++) {
				adapter.dup();
				adapter.push(e);
				adapter.push(Type.getType(exceptions[e]));
				adapter.visitInsn(Opcodes.AASTORE);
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

		// CFMLEngineFactory.getInstance().getCastUtil().toBooleanValue(o);

		// Java Proxy.to...(...);
		int rtn = Opcodes.IRETURN;
		if (classRtn == boolean.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_BOOLEAN);
		else if (classRtn == byte.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_BYTE);
		else if (classRtn == char.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_CHAR);
		else if (classRtn == double.class) {
			rtn = Opcodes.DRETURN;
			adapter.invokeInterface(JAVA_PROXY_UTIL, TO_DOUBLE);
		}
		else if (classRtn == float.class) {
			rtn = Opcodes.FRETURN;
			adapter.invokeInterface(JAVA_PROXY_UTIL, TO_FLOAT);
		}
		else if (classRtn == int.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_INT);
		else if (classRtn == long.class) {
			rtn = Opcodes.LRETURN;
			adapter.invokeInterface(JAVA_PROXY_UTIL, TO_LONG);
		}
		else if (classRtn == short.class) adapter.invokeInterface(JAVA_PROXY_UTIL, TO_SHORT);
		else if (classRtn == void.class) {
			rtn = Opcodes.RETURN;
			adapter.pop();
		}
		else if (classRtn == String.class) {
			rtn = Opcodes.ARETURN;
			adapter.invokeInterface(JAVA_PROXY_UTIL, TO_STRING);
		}
		else {
			rtn = Opcodes.ARETURN;
			adapter.checkCast(typeRtn);
		}

		adapter.visitInsn(rtn);
		adapter.endMethod();
	}

	private static boolean needCastring(Class<?> classRtn) {
		return classRtn == boolean.class || classRtn == byte.class || classRtn == char.class || classRtn == double.class || classRtn == float.class || classRtn == int.class
				|| classRtn == long.class || classRtn == short.class || classRtn == String.class;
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

	private static Object newInstance(ClassLoader cl, String className, ConfigWeb config, Component cfc) throws IllegalArgumentException, InstantiationException,
			IllegalAccessException, InvocationTargetException, SecurityException, NoSuchMethodException, ClassNotFoundException {
		return newInstance(cl.loadClass(className), config, cfc);
	}

	private static Object newInstance(Class<?> _clazz, ConfigWeb config, Component cfc)
			throws IllegalArgumentException, InstantiationException, IllegalAccessException, InvocationTargetException, SecurityException, NoSuchMethodException {
		Constructor<?> constr = _clazz.getConstructor(new Class[] { ConfigWeb.class, Component.class });
		return constr.newInstance(new Object[] { config, cfc });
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

	private static Class<?> boxedClass(Class<?> t) {
		if (t == int.class) return Integer.class;
		if (t == long.class) return Long.class;
		if (t == double.class) return Double.class;
		if (t == boolean.class) return Boolean.class;
		if (t == float.class) return Float.class;
		if (t == short.class) return Short.class;
		if (t == byte.class) return Byte.class;
		if (t == char.class) return Character.class;
		return t;
	}

	private static String unboxMethod(Class<?> t) {
		if (t == int.class) return "intValue";
		if (t == long.class) return "longValue";
		if (t == double.class) return "doubleValue";
		if (t == boolean.class) return "booleanValue";
		if (t == float.class) return "floatValue";
		if (t == short.class) return "shortValue";
		if (t == byte.class) return "byteValue";
		if (t == char.class) return "charValue";
		return null;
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