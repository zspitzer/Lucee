/**
 * Copyright (c) 2014, the Railo Company Ltd.
 * Copyright (c) 2015, Lucee Association Switzerland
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
 */
package lucee.runtime.functions.other;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import lucee.runtime.type.FunctionArgument;
import lucee.commons.lang.ClassException;
import lucee.commons.lang.ClassUtil;
import lucee.commons.lang.ExceptionUtil;
import lucee.runtime.Component;
import lucee.runtime.ComponentImpl;
import lucee.runtime.Page;
import lucee.runtime.PageContext;
import lucee.runtime.PageSource;
import lucee.runtime.component.ComponentLoader;
import lucee.runtime.component.ImportDefintion;
import lucee.runtime.component.ImportDefintionImpl;
import lucee.runtime.exp.ApplicationException;
import lucee.runtime.exp.ExpressionException;
import lucee.runtime.exp.PageException;
import lucee.runtime.functions.orm.EntityNew;
import lucee.runtime.op.Caster;
import lucee.runtime.op.Decision;
import lucee.runtime.type.FunctionValue;
import lucee.runtime.type.Struct;
import lucee.runtime.type.UDF;
import lucee.runtime.type.util.ComponentUtil;
import lucee.runtime.type.util.KeyConstants;
import lucee.runtime.type.Collection.Key;
import lucee.runtime.type.KeyImpl;
import lucee.commons.lang.StringUtil;
import lucee.runtime.reflection.Reflector;

public final class _CreateComponent {

	private static final Object[] EMPTY = new Object[0];
	public static final ImportDefintion JAVA_LANG = new ImportDefintionImpl("java.lang", "*");
	public static ImportDefintion[] EMPTY_ID = new ImportDefintion[0];

	public static int TYPE_BOTH = 1;
	public static int TYPE_JAVA = 2;
	public static int TYPE_CFML = 4;

	public static Object call(PageContext pc, Object[] objArr) throws PageException {
		String path = Caster.toString(objArr[objArr.length - 1]);

		// FUTURE expect this always
		int type = TYPE_BOTH;
		boolean hasType = false;
		boolean isSelf = false;
		if (path.startsWith("type:")) {
			hasType = true;
			if ("type:java".equals(path)) type = TYPE_JAVA;
			else if ("type:cfml".equals(path)) type = TYPE_CFML;
			else if ("type:self".equals(path)) isSelf = true;
			path = Caster.toString(objArr[objArr.length - 2]);
		}

		// FQN fast-path: when the name is unambiguously a JDK fully-qualified name
		// (java.*, javax.*, sun.*, jdk.*), skip the CFC search entirely.
		// _search would walk every component mapping looking for e.g. /java/lang/StringBuilder.cfc
		// and never find one. Only short-circuits when type is TYPE_BOTH (default for new operator).
		boolean skipCfcSearch = type == TYPE_BOTH && isJavaFqn(path);
		ComponentImpl cfc;
		if (isSelf) cfc = newSelf(pc);
		else cfc = (type != TYPE_JAVA && !skipCfcSearch) ? ComponentLoader.searchComponent(pc, null, path, null, null, false, true, true, type == TYPE_CFML) : null;
		// if type is TYPE_CFML we do not have to check for it here anymore, because the line above has a
		// cfc or throws an exception
		Class cls = cfc == null ? cls = loadClass(pc, path, type) : null;

		// Get init method key (already resolved in ComponentImpl constructor)
		Key initKey = cfc != null ? cfc.getInitKey() : KeyConstants._init;

		// no init method HAS_INIT_UNDEFINED part, this was just for older archives not having "hasInit"
		// method
		// FUTURE remove the
		if (cfc != null && (cfc.hasInit() == ComponentUtil.HAS_INIT_FALSE
				|| (cfc.hasInit() == ComponentUtil.HAS_INIT_UNDEFINED && !(cfc.get(pc, initKey, null) instanceof UDF)))) {
			Object[] superArgs = EMPTY;
			if (objArr.length > (hasType ? 2 : 1)) { // we have arguments passed in
				Object arg1 = objArr[0];
				if (arg1 instanceof FunctionValue) {
					Struct args = Caster.toFunctionValues(objArr, 0, objArr.length - (hasType ? 2 : 1));
					EntityNew.setPropeties(pc, cfc, args, true);
					// java-extends: named values are super-ctor candidates too — no init
					// here, so call order is the candidate order; exact-fit-or-loud
					if (cfc.getJavaSuperClass() != null) superArgs = namedSuperArgs(cfc, initKey, args);
				}
				else if (Decision.isStruct(arg1) && !Decision.isComponent(arg1) && objArr.length == (hasType ? 3 : 2)) {
					Struct args = Caster.toStruct(arg1);
					EntityNew.setPropeties(pc, cfc, args, true);
					// struct form: same candidate list, struct order
					if (cfc.getJavaSuperClass() != null) superArgs = namedSuperArgs(cfc, initKey, args);
				}
				else if (cfc.getJavaSuperClass() != null) {
					int len = objArr.length - (hasType ? 2 : 1);
					superArgs = new Object[len];
					for (int i = 0; i < len; i++) {
						if (objArr[i] instanceof FunctionValue) throw new ExpressionException("invalid argument definition, when using named parameters to a function, every parameter must have a name.");
						superArgs[i] = objArr[i];
					}
				}
			}
			return javaSuperWrap(pc, cfc, superArgs);
		}

		Object[] ctorArgs = EMPTY;
		Object rtn;
		// no arguments
		if (objArr.length == (hasType ? 2 : 1)) {
			if (cfc != null) {
				// java-extends: wrap before init — the 4-arg ctor binds the view, so
				// base state written by init lands on the instance CFML holds; the
				// tail wrap is a cache hit (same instance)
				if (cfc.getJavaSuperClass() != null) javaSuperWrap(pc, cfc, EMPTY);
				rtn = cfc.call(pc, initKey, EMPTY);
			}
			else {
				try {
					rtn = ClassUtil.loadInstance(cls);
				}
				catch (ClassException e) {
					throw Caster.toPageException(e);
				}
			}
		}
		// named arguments
		else if (objArr[0] instanceof FunctionValue) {
			if (cfc == null) throw new ApplicationException("named arguments are not supported with classes.");
			Struct args = Caster.toFunctionValues(objArr, 0, objArr.length - (hasType ? 2 : 1));
			// java-extends: named values are super-ctor candidates — init's declared
			// param order first, undeclared names in call order after; exact-fit-or-loud,
			// init still receives everything by name
			if (cfc.getJavaSuperClass() != null) javaSuperWrap(pc, cfc, namedSuperArgs(cfc, initKey, args));
			rtn = cfc.callWithNamedValues(pc, initKey, args);
		}
		// no name arguments
		else {
			Object[] args = new Object[objArr.length - (hasType ? 2 : 1)];
			for (int i = 0; i < objArr.length - (hasType ? 2 : 1); i++) {
				args[i] = objArr[i];
				if (args[i] instanceof FunctionValue)
					throw new ExpressionException("invalid argument definition, when using named parameters to a function, every parameter must have a name.");
			}
			if (cfc != null) {
				if (cfc.getJavaSuperClass() != null) javaSuperWrap(pc, cfc, args);
				rtn = cfc.call(pc, initKey, args);
				ctorArgs = args;
			}
			else {
				try {
					rtn = ClassUtil.loadInstance(cls, args);
				}
				catch (Exception e) {
					throw Caster.toPageException(e);
				}
			}

		}
		if (rtn == null && cfc != null) {
			return javaSuperWrap(pc, cfc, ctorArgs);
		}
		return cfc != null && rtn == cfc ? javaSuperWrap(pc, cfc, ctorArgs) : rtn;
	}

	/**
	 * component extends="java:X": the runtime instance is the ComponentImpl; CFML holds a generated
	 * wrapper that extends X and delegates to it, so the object CFML sees is-a X.
	 */
	public static Object javaSuperWrap(PageContext pc, ComponentImpl cfc, Object[] args) throws PageException {
		if (cfc == null || cfc.getJavaSuperClass() == null) return cfc;
		return Reflector.toJavaProxy(pc, cfc, args);
	}

	/**
	 * Super-ctor candidates from named args: the init's declared params that were
	 * passed, in declared order, then undeclared names in call order — named and
	 * positional are one list, so anything that cannot bind is loud.
	 */
	private static Object[] namedSuperArgs(ComponentImpl cfc, Key initKey, Struct args) {
		UDF init = (UDF) cfc.getMember(0, initKey, false, true);
		FunctionArgument[] declared = init == null ? null : init.getFunctionArguments();
		List<Object> vals = new ArrayList<Object>();
		if (declared != null) {
			for (FunctionArgument a : declared) {
				Iterator<Map.Entry<Key, Object>> it = args.entryIterator();
				while (it.hasNext()) {
					Map.Entry<Key, Object> e = it.next();
					if (e.getKey().equalsIgnoreCase(a.getName())) {
						vals.add(e.getValue());
						break;
					}
				}
			}
		}
		Iterator<Map.Entry<Key, Object>> it = args.entryIterator();
		while (it.hasNext()) {
			Map.Entry<Key, Object> e = it.next();
			boolean isDeclared = false;
			if (declared != null) {
				for (FunctionArgument a : declared) {
					if (e.getKey().equalsIgnoreCase(a.getName())) {
						isDeclared = true;
						break;
					}
				}
			}
			if (!isDeclared) vals.add(e.getValue());
		}
		return vals.toArray();
	}

	/**
	 * "new self()": creates an instance of the component the current function was called on (late
	 * static binding), this is not necessarily the component the function is defined in.
	 */
	private static ComponentImpl newSelf(PageContext pc) throws PageException {
		Component active = pc.getActiveComponent();
		if (!(active instanceof ComponentImpl)) {
			throw new ApplicationException("[new self()] can only be used inside a component, there is no component to create an instance of here");
		}
		return ((ComponentImpl) active).newInstanceOfCalledComponent(pc);
	}

	/**
	 * true for names that can only be JDK classes; packages like jakarta.*, org.w3c.* or org.xml.* are
	 * not included on purpose, because they could collide with user component packages
	 */
	private static boolean isJavaFqn(String path) {
		if (path == null || path.length() < 5) return false;
		return path.startsWith("java.") || path.startsWith("javax.") || path.startsWith("sun.") || path.startsWith("jdk.");
	}

	public static Class loadClass(PageContext pc, String path, int type) throws ApplicationException {
		Class cls = null;
		// no package
		if (path.indexOf('.') == -1) {
			ImportDefintion[] imports = getImportDefintions(pc);
			ImportDefintion id;
			for (int i = 0; i <= imports.length; i++) {
				id = i == imports.length ? JAVA_LANG : imports[i];
				if ("*".equals(id.getName()) || path.equals(id.getName())) {
					try {// TODO do method with defaultValue
						cls = ClassUtil.loadClass(pc, id.getPackage() + "." + path);
						break;
					}
					catch (Exception e) {

					}
				}
			}
		}
		if (cls == null) {
			// fast path: cached resolution via the class lookup cache of the default RPC classloader
			cls = JavaProxy.tryCachedLoad(pc, path);
			if (cls != null) return cls;
			try {
				cls = ClassUtil.loadClass(pc, path);
				JavaProxy.cacheClassLookup(pc, path, cls);
			}
			catch (Exception e) {
				ApplicationException ae = new ApplicationException("could not find " + (type == TYPE_BOTH ? "component or class" : "class") + "  with name [" + path + "]");
				ExceptionUtil.initCauseEL(ae, e);
				throw ae;
			}
		}
		return cls;
	}

	public static ImportDefintion[] getImportDefintions(PageContext pc) {
		PageSource currPS = pc.getCurrentPageSource(null);

		ImportDefintion[] importDefintions = null;
		if (currPS != null) {
			Page currP;
			Component cfc = pc.getActiveComponent();
			if (cfc instanceof ComponentImpl && currPS.equals(cfc.getPageSource())) {
				importDefintions = ((ComponentImpl) cfc)._getImportDefintions();
			}
			else if ((currP = currPS.loadPage(pc, false, null)) != null) {
				importDefintions = currP.getImportDefintions();
			}
		}
		if (importDefintions == null) return EMPTY_ID;
		return importDefintions;
	}

}