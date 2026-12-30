package lucee.transformer.bytecode.util;

import static lucee.transformer.bytecode.util.JavaProxyFactory.*;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.GeneratorAdapter;
import org.objectweb.asm.commons.Method;

import lucee.commons.lang.StringUtil;
import lucee.runtime.Component;
import lucee.runtime.ComponentImpl;
import lucee.runtime.config.ConfigWeb;
import lucee.runtime.java.ComponentProxy;
import lucee.runtime.java.JavaSuperUtil;
import lucee.runtime.type.UDF;

final class JavaProxyClassBuilder {

	private static final Type COMPONENT_TYPE = Type.getType(Component.class);
	private static final Type COMPONENT_IMPL_TYPE = Type.getType(ComponentImpl.class);
	private static final Type CONFIG_TYPE = Type.getType(ConfigWeb.class);
	private static final Type UDF_TYPE = Type.getType(UDF.class);
	private static final Method SET_JAVA_PROXY = new Method("setJavaProxy", Type.VOID_TYPE, new Type[] { Types.OBJECT });
	private static final Method CALL_NO_ARG_INIT = new Method("callNoArgInit", Type.VOID_TYPE, new Type[] { Types.PAGE_CONTEXT, COMPONENT_TYPE });
	private static final Method GET_COMPONENT = new Method("getComponent", COMPONENT_TYPE, new Type[0]);
	private static final Method READ_RESOLVE = new Method("readResolve", Types.OBJECT, new Type[0]);

	private final Component cfc;
	private final Class<?> extendz;
	private final Class<?>[] interfaces;
	private final ClassLoader cl;
	private final String classPath;
	private final Type thisType;

	JavaProxyClassBuilder(Component cfc, Class<?> extendz, Class<?>[] interfaces, ClassLoader cl, String className) {
		this.cfc = cfc;
		this.extendz = extendz;
		this.interfaces = interfaces;
		this.cl = cl;
		this.classPath = className.replace('.', '/');
		this.thisType = Type.getObjectType(classPath);
	}

	byte[] build() throws IOException {
		ClassWriter cw = ASMUtil.getClassWriter();
		Type typeExtends = Type.getType(extendz);
		List<Class<?>> bridgeInterfaces = JavaProxyMethodEmitter.superBridgeInterfaces(cfc, cl, interfaces, extendz);
		Type[] typeInterfaces = ASMUtil.toTypes(interfaces);
		boolean javaExtends = extendz != Object.class;
		boolean addSerializable = javaExtends;
		if (addSerializable) for (Type t: typeInterfaces) {
			if ("java/io/Serializable".equals(t.getInternalName())) {
				addSerializable = false;
				break;
			}
		}
		String[] strInterfaces = new String[typeInterfaces.length + 1 + (addSerializable ? 1 : 0) + bridgeInterfaces.size()];
		for (int i = 0; i < typeInterfaces.length; i++) {
			strInterfaces[i] = typeInterfaces[i].getInternalName();
		}
		int off = typeInterfaces.length;
		strInterfaces[off] = Type.getType(ComponentProxy.class).getInternalName();
		int bridgeOff = off + 1;
		if (addSerializable) strInterfaces[bridgeOff++] = "java/io/Serializable";
		for (int i = 0; i < bridgeInterfaces.size(); i++) {
			strInterfaces[bridgeOff + i] = Type.getInternalName(bridgeInterfaces.get(i));
		}

		cw.visit(ASMUtil.getJavaVersionForBytecodeGeneration(), Opcodes.ACC_PUBLIC, classPath, null, typeExtends.getInternalName(), strInterfaces);
		cw.visitField(Opcodes.ACC_PUBLIC, "cfc", COMPONENT_NAME, null, null).visitEnd();
		cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_TRANSIENT, "config", CONFIG_WEB_NAME, null, null).visitEnd();

		emitGetComponent(cw);
		String descriptor = 'L' + classPath + ';';
		Constructor<?>[] superCtors = JavaSuperUtil.superCtorCandidates(extendz);
		boolean hasNoArgSuper = extendz == Object.class;
		if (!hasNoArgSuper) {
			for (Constructor<?> c: superCtors) {
				if (c.getParameterTypes().length == 0) {
					hasNoArgSuper = true;
					break;
				}
			}
		}
		if (hasNoArgSuper) emitNoArgCtor(cw, typeExtends, descriptor);
		emitArgsCtor(cw, typeExtends, descriptor, superCtors);
		if (javaExtends) emitReadResolve(cw);
		emitToComponent(cw, descriptor);

		Set<Class> cDone = new HashSet<Class>();
		Map<String, Class> mDone = new HashMap<String, Class>();
		JavaProxyMethodEmitter.emitComponentMethods(cw, cDone, mDone, cfc, extendz, interfaces, cl, classPath);
		cw.visitEnd();
		return cw.toByteArray();
	}

	static byte[] buildUdf(UDF udf, Class<?> interf, String className) throws IOException {
		ClassWriter cw = ASMUtil.getClassWriter();
		cw.visit(ASMUtil.getJavaVersionForBytecodeGeneration(), Opcodes.ACC_PUBLIC, className, null, Types.OBJECT.getInternalName(),
				new String[] { Type.getType(interf).getInternalName() });
		cw.visitField(Opcodes.ACC_PRIVATE, "udf", UDF_NAME, null, null).visitEnd();
		cw.visitField(Opcodes.ACC_PRIVATE, "config", CONFIG_WEB_NAME, null, null).visitEnd();

		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_UDF, null, null, cw);
		Label begin = adapter.newLabel();
		Label end = adapter.newLabel();
		Type thisType = Type.getObjectType(className);
		adapter.mark(begin);
		adapter.loadThis();
		adapter.invokeConstructor(Types.OBJECT, SUPER_CONSTRUCTOR);
		adapter.loadThis();
		adapter.loadArg(0);
		adapter.putField(thisType, "config", CONFIG_TYPE);
		adapter.loadThis();
		adapter.loadArg(1);
		adapter.putField(thisType, "udf", UDF_TYPE);
		adapter.returnValue();
		adapter.mark(end);
		adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1);
		adapter.visitLocalVariable("udf", UDF_NAME, null, begin, end, 2);
		adapter.endMethod();

		Set<Class> cDone = new HashSet<Class>();
		Map<String, Class> mDone = new HashMap<String, Class>();
		JavaProxyMethodEmitter.emitUdfMethods(cw, cDone, mDone, udf, interf, className);
		cw.visitEnd();
		return cw.toByteArray();
	}

	private void emitGetComponent(ClassWriter cw) {
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, GET_COMPONENT, null, null, cw);
		adapter.loadThis();
		adapter.getField(thisType, "cfc", COMPONENT_TYPE);
		adapter.returnValue();
		adapter.endMethod();
	}

	private void bindJavaProxy(GeneratorAdapter adapter) {
		adapter.loadThis();
		adapter.getField(thisType, "cfc", COMPONENT_TYPE);
		adapter.checkCast(COMPONENT_IMPL_TYPE);
		adapter.loadThis();
		adapter.invokeVirtual(COMPONENT_IMPL_TYPE, SET_JAVA_PROXY);
	}

	private void emitNoArgCtor(ClassWriter cw, Type typeExtends, String descriptor) {
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_CFC_0, null, null, cw);
		Label begin = adapter.newLabel();
		Label end = adapter.newLabel();
		Label havePc = adapter.newLabel();
		adapter.mark(begin);
		adapter.loadThis();
		adapter.invokeConstructor(typeExtends, SUPER_CONSTRUCTOR);

		adapter.invokeStatic(CFML_ENGINE_FACTORY, GET_INSTANCE);
		adapter.push(false);
		adapter.invokeInterface(CFML_ENGINE, GET_THREAD_PAGECONTEXT);
		adapter.storeLocal(1, Types.PAGE_CONTEXT);
		adapter.loadLocal(1, Types.PAGE_CONTEXT);
		adapter.ifNonNull(havePc);
		adapter.invokeStatic(Types.PAGE_CONTEXT_UTIL, CREATE_PAGECONTEXT);
		adapter.storeLocal(1, Types.PAGE_CONTEXT);
		adapter.mark(havePc);

		adapter.loadThis();
		adapter.loadLocal(1, Types.PAGE_CONTEXT);
		adapter.invokeVirtual(Types.PAGE_CONTEXT, GET_CONFIG);
		adapter.putField(thisType, "config", CONFIG_TYPE);

		String sub = ((ComponentImpl) cfc).getSubName();
		adapter.loadThis();
		adapter.loadLocal(1, Types.PAGE_CONTEXT);
		if (!StringUtil.isEmpty(sub)) {
			if (((ComponentImpl) cfc).getInline()) {
				adapter.push(((ComponentImpl) cfc).getPageSource().getRealpathWithVirtual());
				adapter.push(sub);
				adapter.invokeVirtual(Types.PAGE_CONTEXT, LOAD_INLINE);
			}
			else {
				adapter.push(cfc.getAbsName() + "$" + sub);
				adapter.invokeVirtual(Types.PAGE_CONTEXT, LOAD_COMPONENT);
			}
		}
		else {
			adapter.push(cfc.getAbsName());
			adapter.invokeVirtual(Types.PAGE_CONTEXT, LOAD_COMPONENT);
		}
		adapter.putField(thisType, "cfc", COMPONENT_TYPE);

		bindJavaProxy(adapter);

		adapter.loadLocal(1, Types.PAGE_CONTEXT);
		adapter.loadThis();
		adapter.getField(thisType, "cfc", COMPONENT_TYPE);
		adapter.invokeStatic(JAVA_SUPER_UTIL, CALL_NO_ARG_INIT);
		adapter.returnValue();
		adapter.mark(end);
		adapter.visitLocalVariable("this", descriptor, null, begin, end, 0);
		adapter.visitLocalVariable("pc", ASMUtil.getDescriptor(Types.PAGE_CONTEXT), null, begin, end, 1);
		adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1);
		adapter.visitLocalVariable("cfc", COMPONENT_NAME, null, begin, end, 2);
		adapter.endMethod();
	}

	private void emitArgsCtor(ClassWriter cw, Type typeExtends, String descriptor, Constructor<?>[] superCtors) {
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, CONSTRUCTOR_CONFIG_CFC_ARGS, null, null, cw);
		Label begin = adapter.newLabel();
		Label lThrow = adapter.newLabel();
		Label end = adapter.newLabel();
		adapter.mark(begin);
		adapter.loadArg(3);
		adapter.ifZCmp(GeneratorAdapter.LT, lThrow);
		for (int k = 0; k < superCtors.length; k++) {
			Label lNext = adapter.newLabel();
			adapter.loadArg(3);
			adapter.push(k);
			adapter.ifICmp(GeneratorAdapter.NE, lNext);
			adapter.loadThis();
			Class<?>[] pts = superCtors[k].getParameterTypes();
			boolean varargs = superCtors[k].isVarArgs();
			int fixed = varargs ? pts.length - 1 : pts.length;
			for (int i = 0; i < fixed; i++) {
				adapter.loadArg(2);
				adapter.push(i);
				adapter.arrayLoad(Types.OBJECT);
				adapter.unbox(Type.getType(pts[i]));
			}
			if (varargs) {
				Class<?> comp = pts[fixed].getComponentType();
				Type compType = Type.getType(comp);
				adapter.loadArg(2);
				adapter.arrayLength();
				adapter.push(fixed);
				adapter.math(GeneratorAdapter.SUB, Type.INT_TYPE);
				adapter.newArray(compType);
				adapter.push(fixed);
				adapter.storeLocal(5, Type.INT_TYPE);
				Label lCond = adapter.newLabel();
				Label lBody = adapter.newLabel();
				adapter.goTo(lCond);
				adapter.mark(lBody);
				adapter.dup();
				adapter.loadArg(2);
				adapter.loadLocal(5, Type.INT_TYPE);
				adapter.arrayLoad(Types.OBJECT);
				adapter.unbox(compType);
				adapter.loadLocal(5, Type.INT_TYPE);
				if (fixed > 0) {
					adapter.push(fixed);
					adapter.math(GeneratorAdapter.SUB, Type.INT_TYPE);
				}
				adapter.swap();
				adapter.arrayStore(compType);
				adapter.loadLocal(5, Type.INT_TYPE);
				adapter.push(1);
				adapter.math(GeneratorAdapter.ADD, Type.INT_TYPE);
				adapter.storeLocal(5, Type.INT_TYPE);
				adapter.mark(lCond);
				adapter.loadLocal(5, Type.INT_TYPE);
				adapter.loadArg(2);
				adapter.arrayLength();
				adapter.ifICmp(GeneratorAdapter.LT, lBody);
			}
			adapter.invokeConstructor(typeExtends, new Method("<init>", Types.VOID, ASMUtil.toTypes(pts)));
			adapter.loadThis();
			adapter.loadArg(0);
			adapter.putField(thisType, "config", CONFIG_TYPE);
			adapter.loadThis();
			adapter.loadArg(1);
			adapter.putField(thisType, "cfc", COMPONENT_TYPE);
			bindJavaProxy(adapter);
			adapter.returnValue();
			adapter.mark(lNext);
		}
		adapter.mark(lThrow);
		adapter.throwException(Type.getType(IllegalStateException.class), "no matching super constructor - factory guard should have caught this");
		adapter.mark(end);
		adapter.visitLocalVariable("this", descriptor, null, begin, end, 0);
		adapter.visitLocalVariable("config", CONFIG_WEB_NAME, null, begin, end, 1);
		adapter.visitLocalVariable("cfc", COMPONENT_NAME, null, begin, end, 2);
		adapter.visitLocalVariable("args", Type.getDescriptor(Object[].class), null, begin, end, 3);
		adapter.visitLocalVariable("sel", Type.getType(int.class).getDescriptor(), null, begin, end, 4);
		adapter.endMethod();
	}

	private void emitReadResolve(ClassWriter cw) {
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PRIVATE, READ_RESOLVE, null, null, cw);
		adapter.loadThis();
		adapter.getField(thisType, "cfc", COMPONENT_TYPE);
		adapter.checkCast(COMPONENT_IMPL_TYPE);
		adapter.loadThis();
		adapter.invokeVirtual(COMPONENT_IMPL_TYPE, SET_JAVA_PROXY);
		adapter.loadThis();
		adapter.returnValue();
		adapter.endMethod();
	}

	private void emitToComponent(ClassWriter cw, String descriptor) {
		GeneratorAdapter adapter = new GeneratorAdapter(Opcodes.ACC_PUBLIC, TO_COMPONENT, null, null, cw);
		Label begin = adapter.newLabel();
		Label end = adapter.newLabel();
		adapter.mark(begin);
		adapter.loadThis();
		adapter.getField(thisType, "cfc", COMPONENT_TYPE);
		adapter.returnValue();
		adapter.mark(end);
		adapter.visitLocalVariable("this", descriptor, null, begin, end, 0);
		adapter.endMethod();
	}

	// keep unused import clean? ConfigWeb used in CONFIG_TYPE, PageContext used CREATE...
}
