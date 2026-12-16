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
package lucee.runtime.type.util;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import lucee.runtime.PageContextImpl;
import lucee.runtime.type.FunctionValue;
import lucee.runtime.type.FunctionValueImpl;
import lucee.runtime.type.StructImpl;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoublePredicate;
import java.util.function.DoubleSupplier;
import java.util.function.DoubleToIntFunction;
import java.util.function.DoubleToLongFunction;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.function.IntToDoubleFunction;
import java.util.function.IntToLongFunction;
import java.util.function.IntUnaryOperator;
import java.util.function.LongBinaryOperator;
import java.util.function.LongConsumer;
import java.util.function.LongFunction;
import java.util.function.LongPredicate;
import java.util.function.LongSupplier;
import java.util.function.LongToDoubleFunction;
import java.util.function.LongToIntFunction;
import java.util.function.LongUnaryOperator;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ObjIntConsumer;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToDoubleBiFunction;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntBiFunction;
import java.util.function.ToIntFunction;
import java.util.function.ToLongBiFunction;
import java.util.function.ToLongFunction;

import lucee.commons.lang.StringUtil;
import lucee.runtime.Component;
import lucee.runtime.JF;
import lucee.runtime.PageContext;
import lucee.runtime.dump.DumpData;
import lucee.runtime.dump.DumpProperties;
import lucee.runtime.dump.DumpRow;
import lucee.runtime.dump.DumpTable;
import lucee.runtime.dump.SimpleDumpData;
import lucee.runtime.exp.ApplicationException;
import lucee.runtime.exp.ExpressionException;
import lucee.runtime.exp.PageException;
import lucee.runtime.exp.PageExceptionImpl;
import lucee.runtime.op.Caster;
import lucee.runtime.type.Collection;
import lucee.runtime.type.Collection.Key;
import lucee.runtime.type.FunctionArgument;
import lucee.runtime.type.KeyImpl;
import lucee.runtime.type.Struct;
import lucee.runtime.type.UDF;
import lucee.runtime.type.UDFGSProperty;
import lucee.runtime.type.UDFImpl;
import lucee.runtime.type.scope.Argument;
import lucee.runtime.type.scope.ArgumentIntKey;
import lucee.transformer.library.function.FunctionLibFunction;
import lucee.transformer.library.function.FunctionLibFunctionArg;

public final class UDFUtil {

	public static final short TYPE_UDF = 1;
	public static final short TYPE_BIF = 2;
	public static final short TYPE_CLOSURE = 4;
	public static final short TYPE_LAMBDA = 8;

	private static final char CACHE_DEL = ';';
	private static final char CACHE_DEL2 = ':';

	private static final FunctionArgument[] EMPTY = new FunctionArgument[0];

	/**
	 * add detailed function documentation to the exception
	 * 
	 * @param pe
	 * @param flf
	 */
	public static void addFunctionDoc(PageExceptionImpl pe, FunctionLibFunction flf) {
		ArrayList<FunctionLibFunctionArg> args = flf.getArg();
		Iterator<FunctionLibFunctionArg> it = args.iterator();

		// Pattern
		StringBuilder pattern = new StringBuilder(flf.getName());
		StringBuilder end = new StringBuilder();
		pattern.append("(");
		FunctionLibFunctionArg arg;
		int c = 0;
		while (it.hasNext()) {
			arg = it.next();
			if (!arg.isRequired()) {
				pattern.append(" [");
				end.append("]");
			}
			if (c++ > 0) pattern.append(", ");
			pattern.append(arg.getName());
			pattern.append(":");
			pattern.append(arg.getTypeAsString());

		}
		pattern.append(end);
		pattern.append("):");
		pattern.append(flf.getReturnTypeAsString());

		pe.setAdditional(KeyConstants._Pattern, pattern);

		// Documentation
		StringBuilder doc = new StringBuilder(flf.getDescription());
		StringBuilder req = new StringBuilder();
		StringBuilder opt = new StringBuilder();
		StringBuilder tmp;
		doc.append("\n");

		it = args.iterator();
		while (it.hasNext()) {
			arg = it.next();
			tmp = arg.isRequired() ? req : opt;

			tmp.append("- ");
			tmp.append(arg.getName());
			tmp.append(" (");
			tmp.append(arg.getTypeAsString());
			tmp.append("): ");
			tmp.append(arg.getDescription());
			tmp.append("\n");
		}

		if (req.length() > 0) doc.append("\nRequired:\n").append(req);
		if (opt.length() > 0) doc.append("\nOptional:\n").append(opt);

		pe.setAdditional(KeyConstants._Documentation, doc);

	}

	// used in extension axis
	public static void argumentCollection(Struct values) {
		argumentCollection(values, EMPTY, -1);
	}

	public static void argumentCollection(Struct values, FunctionArgument[] funcArgs, int restIndex) {
		Object value = values.removeEL(KeyConstants._argumentCollection);
		if (value == null) return;
		value = Caster.unwrap(value, value);
		if (value instanceof Argument) {
			flattenArgument(values, (Argument) value, funcArgs, restIndex);
			return;
		}
		if (value instanceof Collection) {
			flattenCollection(values, (Collection) value);
			return;
		}
		if (value instanceof Map) {
			flattenMap(values, (Map) value);
			return;
		}
		if (value instanceof List) {
			flattenList(values, (List) value);
			return;
		}
		values.setEL(KeyConstants._argumentCollection, value);
	}

	private static void flattenArgument(Struct values, Argument argColl, FunctionArgument[] funcArgs, int restIndex) {
		// rest is the slow path: a UDF that declares ...rest pays the LDEV-6947 positional routing, everyone else
		// walks the clean pre-rest shape. restIndex is a per-instance field read, monomorphic per call site.
		if ( restIndex >= 0 ) {
			flattenArgumentRest( values, argColl, funcArgs, restIndex );
			return;
		}
		flattenArgumentFast( values, argColl, funcArgs );
	}

	private static void flattenArgumentFast(Struct values, Argument argColl, FunctionArgument[] funcArgs) {
		Iterator<Key> it = argColl.keyIterator();
		Key k;
		while (it.hasNext()) {
			k = it.next();
			if (k instanceof ArgumentIntKey) {
				int pos = ((ArgumentIntKey) k).getIntKey() - 1;
				if (funcArgs.length > pos) {
					if (!values.containsKey(funcArgs[pos].getName())) values.setEL(funcArgs[pos].getName(), argColl.get(k, Argument.NULL));
					else values.setEL(k, argColl.get(k, Argument.NULL));
				}
				else if (!values.containsKey(k)) {
					values.setEL(k, argColl.get(k, Argument.NULL));
				}
			}
			else if (!values.containsKey(k)) {
				values.setEL(k, argColl.get(k, Argument.NULL));
			}
		}
	}


	private static void flattenArgumentRest(Struct values, Argument argColl, FunctionArgument[] funcArgs, int restIndex) {
		Iterator<Key> it = argColl.keyIterator();
		Key k;
		while (it.hasNext()) {
			k = it.next();
			// LDEV-6947: every positional key at or past the rest parameter
			// must stay positional, so defineArguments can gather the surplus
			// into an array. Use the integer key (1-based), not the loop index,
			// because a forwarded arguments scope can have named keys in front
			// of the leftover positionals. Surplus keys after the rest slot
			// would otherwise be mapped onto rest as a scalar.
			if (k instanceof ArgumentIntKey) {
				int idx = ((ArgumentIntKey) k).getIntKey() - 1;
				if (idx >= restIndex) {
					// resolveRest gathers surplus by the key's own position - no renumbering needed
					if (!values.containsKey(k)) values.setEL(k, argColl.get(k, Argument.NULL));
					continue;
				}
				// non-surplus int key: route to its declared slot by position
				if (funcArgs.length > idx) {
					if (idx == restIndex) {
						if (!values.containsKey(k)) values.setEL(k, argColl.get(k, Argument.NULL));
					}
					else if (!values.containsKey(funcArgs[idx].getName())) values.setEL(funcArgs[idx].getName(), argColl.get(k, Argument.NULL));
					else values.setEL(k, argColl.get(k, Argument.NULL));
				}
				else if (!values.containsKey(k)) {
					values.setEL(k, argColl.get(k, Argument.NULL));
				}
			}
			else if (!values.containsKey(k)) {
				values.setEL(k, argColl.get(k, Argument.NULL));
			}
		}
	}
	private static void flattenCollection(Struct values, Collection argColl) {
		// Collection.Key[] keys = argColl.keys();
		Iterator<Key> it = argColl.keyIterator();
		Key k;
		while (it.hasNext()) {
			k = it.next();
			if (!values.containsKey(k)) {
				values.setEL(k, argColl.get(k, Argument.NULL));
			}
		}
	}

	private static void flattenMap(Struct values, Map map) {
		Iterator it = map.entrySet().iterator();
		Map.Entry entry;
		Key key;
		while (it.hasNext()) {
			entry = (Entry) it.next();
			key = Caster.toKey(entry.getKey(), null);
			if (!values.containsKey(key)) {
				values.setEL(key, entry.getValue());
			}
		}
	}

	private static void flattenList(Struct values, List list) {
		Iterator it = list.iterator();
		Object v;
		int index = 0;
		Key k;
		while (it.hasNext()) {
			v = it.next();
			k = ArgumentIntKey.init(++index);
			if (!values.containsKey(k)) {
				values.setEL(k, v);
			}
		}
	}

	public static String toReturnFormat(int returnFormat, String defaultValue) {
		if (UDF.RETURN_FORMAT_WDDX == returnFormat) return "wddx";
		else if (UDF.RETURN_FORMAT_JSON == returnFormat) return "json";
		else if (UDF.RETURN_FORMAT_PLAIN == returnFormat) return "plain";
		else if (UDF.RETURN_FORMAT_SERIALIZE == returnFormat) return "cfml";
		else if (UDF.RETURN_FORMAT_JAVA == returnFormat) return "java";
		// NO XML else if(UDF.RETURN_FORMAT_XML==returnFormat) return "xml";
		else return defaultValue;
	}

	public static boolean isValidReturnFormat(int returnFormat) {
		return toReturnFormat(returnFormat, null) != null;
	}

	public static int toReturnFormat(String[] returnFormats, int defaultValue) {
		if (ArrayUtil.isEmpty(returnFormats)) return defaultValue;
		int rf;
		for (int i = 0; i < returnFormats.length; i++) {
			rf = toReturnFormat(returnFormats[i].trim(), -1);
			if (rf != -1) return rf;
		}
		return defaultValue;
	}

	public static int toReturnFormat(String returnFormat, int defaultValue) {
		if (StringUtil.isEmpty(returnFormat, true)) return defaultValue;

		returnFormat = returnFormat.trim().toLowerCase();
		if ("wddx".equals(returnFormat)) return UDF.RETURN_FORMAT_WDDX;
		else if ("json".equals(returnFormat)) return UDF.RETURN_FORMAT_JSON;
		else if ("plain".equals(returnFormat)) return UDF.RETURN_FORMAT_PLAIN;
		else if ("text".equals(returnFormat)) return UDF.RETURN_FORMAT_PLAIN;
		else if ("serialize".equals(returnFormat)) return UDF.RETURN_FORMAT_SERIALIZE;
		else if ("cfml".equals(returnFormat)) return UDF.RETURN_FORMAT_SERIALIZE;
		else if ("cfm".equals(returnFormat)) return UDF.RETURN_FORMAT_SERIALIZE;
		else if ("xml".equals(returnFormat)) return UDF.RETURN_FORMAT_XML;
		else if ("java".equals(returnFormat)) return UDF.RETURN_FORMAT_JAVA;
		return defaultValue;
	}

	public static int toReturnFormat(String returnFormat) throws ExpressionException {
		int rf = toReturnFormat(returnFormat, -1);
		if (rf != -1) return rf;
		throw new ExpressionException("Invalid returnFormat definition [" + returnFormat + "], valid values are [wddx,plain,json,cfml]");
	}

	public static String toReturnFormat(int returnFormat) throws ExpressionException {
		if (UDF.RETURN_FORMAT_WDDX == returnFormat) return "wddx";
		else if (UDF.RETURN_FORMAT_JSON == returnFormat) return "json";
		else if (UDF.RETURN_FORMAT_PLAIN == returnFormat) return "plain";
		else if (UDF.RETURN_FORMAT_SERIALIZE == returnFormat) return "cfml";
		else if (UDF.RETURN_FORMAT_JAVA == returnFormat) return "java";
		else if (UDF.RETURN_FORMAT_XML == returnFormat) return "xml";
		else throw new ExpressionException("Invalid returnFormat definition, valid values are [wddx,plain,json,cfml]");
	}

	public static DumpData toDumpData(PageContext pageContext, int maxlevel, DumpProperties dp, UDF udf, short type) {

		if (!dp.getShowUDFs()) {
			if (TYPE_UDF == type) return new SimpleDumpData("<UDF>");
			if (TYPE_BIF == type) return new SimpleDumpData("<BIF>");
			if (TYPE_CLOSURE == type) return new SimpleDumpData("<Closure>");
			if (TYPE_LAMBDA == type) return new SimpleDumpData("<Lambda>");
		}

		boolean isJavaFunction = udf instanceof JF;
		Class<?> jf = UDFUtil.getJavaFunction(udf);

		// arguments
		FunctionArgument[] args = udf.getFunctionArguments();

		DumpTable atts;
		if (isJavaFunction) atts = new DumpTable("udf", "#7aa7ce", "#e2eb8b", "#000000");
		else if (TYPE_UDF == type) atts = new DumpTable("udf", "#ca5095", "#e9accc", "#000000");
		else if (TYPE_CLOSURE == type) atts = new DumpTable("udf", "#9cb770", "#c7e1ba", "#000000");
		else if (TYPE_BIF == type) atts = new DumpTable("udf", "#e1c039", "#f1e2a3", "#000000");
		else atts = new DumpTable("udf", "#f3d5bd", "#f6e4cc", "#000000");

		atts.appendRow(new DumpRow(63, isJavaFunction
				? new DumpData[] { new SimpleDumpData("label"), new SimpleDumpData("name"), new SimpleDumpData("required"), new SimpleDumpData("type"), new SimpleDumpData("hint") }
				: new DumpData[] { new SimpleDumpData("label"), new SimpleDumpData("name"), new SimpleDumpData("required"), new SimpleDumpData("type"),
						new SimpleDumpData("default"), new SimpleDumpData("hint") }

		));
		for (int i = 0; i < args.length; i++) {
			FunctionArgument arg = args[i];
			DumpData def;
			try {
				Object oa = udf.getDefaultValue(pageContext, i, null);
				if (oa == null) oa = "null";
				def = new SimpleDumpData(Caster.toString(oa));
			}
			catch (PageException e) {
				def = new SimpleDumpData("");
			}
			if (isJavaFunction) atts.appendRow(new DumpRow(0, new DumpData[] { new SimpleDumpData(arg.getDisplayName()), new SimpleDumpData(arg.getName().getString()),
					new SimpleDumpData(arg.isRequired()), new SimpleDumpData(arg.getTypeAsString()), new SimpleDumpData(arg.getHint()) }));
			else atts.appendRow(new DumpRow(0, new DumpData[] { new SimpleDumpData(arg.getDisplayName()), new SimpleDumpData(arg.getName().getString()),
					new SimpleDumpData(arg.isRequired()), new SimpleDumpData(arg.getTypeAsString()), def, new SimpleDumpData(arg.getHint()) }));
			// atts.setRow(0,arg.getHint());

		}
		DumpTable func;
		String label = udf.getDisplayName();
		if (TYPE_CLOSURE == type) {
			func = new DumpTable("#9cb770", "#c7e1ba", "#000000");
			func.setTitle((isJavaFunction ? "Java " : "") + (StringUtil.isEmpty(label) ? "Closure" : "Closure " + label));
		}
		else if (TYPE_UDF == type) {
			func = isJavaFunction ? new DumpTable("#7aa7ce", "#e2eb8b", "#000000") : new DumpTable("#ca5095", "#e9accc", "#000000");
			String f = isJavaFunction ? "Java Function " : "Function ";
			try {
				f = StringUtil.ucFirst(ComponentUtil.toStringAccess(udf.getAccess()).toLowerCase()) + " " + f;
			}
			catch (ApplicationException e) {
			}
			f += udf.getFunctionName();
			if (udf instanceof UDFGSProperty) f += " (generated)";
			func.setTitle(f);
		}
		else if (TYPE_BIF == type) {
			String f = "Built in Function " + (!StringUtil.isEmpty(label) ? label : udf.getFunctionName());
			func = new DumpTable("#e1c039", "#f1e2a3", "#000000");
			func.setTitle(f);
		}
		else {
			func = new DumpTable("#f3d5bd", "#f6e4cc", "#000000");
			func.setTitle(StringUtil.isEmpty(label) ? "Lambda" : "Lambda " + label);
		}

		// Source
		String src = udf.getSource();
		if (!StringUtil.isEmpty(src)) func.setComment("source: " + src);

		if (jf != null) func.setComment("implements: " + jf.getName());

		String hint = udf.getHint();
		String desc = udf.getDescription();
		if (!StringUtil.isEmpty(desc)) addComment(func, desc);
		if (!StringUtil.isEmpty(hint)) addComment(func, hint);
		if (Component.MODIFIER_NONE != udf.getModifier()) func.appendRow(1, new SimpleDumpData("modifier"), new SimpleDumpData(ComponentUtil.toModifier(udf.getModifier(), "")));
		func.appendRow(1, new SimpleDumpData("arguments"), atts);
		func.appendRow(1, new SimpleDumpData("return type"), new SimpleDumpData(udf.getReturnTypeAsString()));
		return func;
	}

	private static Class<?> getJavaFunction(UDF udf) {
		if (udf instanceof UDFImpl) return null;

		if (udf instanceof BiConsumer) return BiConsumer.class;
		if (udf instanceof BiFunction) return BiFunction.class;
		if (udf instanceof BiPredicate) return BiPredicate.class;
		if (udf instanceof BooleanSupplier) return BooleanSupplier.class;
		if (udf instanceof Consumer) return Consumer.class;
		if (udf instanceof DoubleBinaryOperator) return DoubleBinaryOperator.class;
		if (udf instanceof DoubleConsumer) return DoubleConsumer.class;
		if (udf instanceof DoubleFunction) return DoubleFunction.class;
		if (udf instanceof DoublePredicate) return DoublePredicate.class;
		if (udf instanceof DoubleSupplier) return DoubleSupplier.class;
		if (udf instanceof DoubleToIntFunction) return DoubleToIntFunction.class;
		if (udf instanceof DoubleToLongFunction) return DoubleToLongFunction.class;
		if (udf instanceof DoubleUnaryOperator) return DoubleUnaryOperator.class;
		if (udf instanceof Function) return Function.class;
		if (udf instanceof IntBinaryOperator) return IntBinaryOperator.class;
		if (udf instanceof IntConsumer) return IntConsumer.class;
		if (udf instanceof IntFunction) return IntFunction.class;
		if (udf instanceof IntPredicate) return IntPredicate.class;
		if (udf instanceof IntSupplier) return IntSupplier.class;
		if (udf instanceof IntToDoubleFunction) return IntToDoubleFunction.class;
		if (udf instanceof IntToLongFunction) return IntToLongFunction.class;
		if (udf instanceof IntUnaryOperator) return IntUnaryOperator.class;
		if (udf instanceof LongBinaryOperator) return LongBinaryOperator.class;
		if (udf instanceof LongConsumer) return LongConsumer.class;
		if (udf instanceof LongFunction) return LongFunction.class;
		if (udf instanceof LongPredicate) return LongPredicate.class;
		if (udf instanceof LongSupplier) return LongSupplier.class;
		if (udf instanceof LongToDoubleFunction) return LongToDoubleFunction.class;
		if (udf instanceof LongToIntFunction) return LongToIntFunction.class;
		if (udf instanceof LongUnaryOperator) return LongUnaryOperator.class;
		if (udf instanceof ObjDoubleConsumer) return ObjDoubleConsumer.class;
		if (udf instanceof ObjIntConsumer) return ObjIntConsumer.class;
		if (udf instanceof ObjLongConsumer) return ObjLongConsumer.class;
		if (udf instanceof Predicate) return Predicate.class;
		if (udf instanceof Supplier) return Supplier.class;
		if (udf instanceof ToDoubleBiFunction) return ToDoubleBiFunction.class;
		if (udf instanceof ToDoubleFunction) return ToDoubleFunction.class;
		if (udf instanceof ToIntBiFunction) return ToIntBiFunction.class;
		if (udf instanceof ToIntFunction) return ToIntFunction.class;
		if (udf instanceof ToLongBiFunction) return ToLongBiFunction.class;
		if (udf instanceof ToLongFunction) return ToLongFunction.class;

		return null;
	}

	private static void addComment(DumpTable dt, String comment) {
		if (StringUtil.isEmpty(dt.getComment()) || dt.getComment().indexOf(comment) != -1) dt.setComment(comment);
		else dt.setComment(dt.getComment() + "\n" + comment);
	}

	public static int capForArgColl(FunctionValue argColl, int fallback) {
		if (argColl instanceof FunctionValueImpl) {
			Object argCollValue = ((FunctionValueImpl) argColl).getValue();
			if (argCollValue instanceof Argument) return Math.max(fallback, ((Argument) argCollValue).size());
			return capForArgCollSlow(argCollValue, fallback);
		}
		return fallback;
	}

	private static int capForArgCollSlow(Object argCollValue, int fallback) {
		if (argCollValue instanceof Collection) return Math.max(fallback, ((Collection) argCollValue).size());
		if (argCollValue instanceof Map) return Math.max(fallback, ((Map) argCollValue).size());
		if (argCollValue instanceof List) return Math.max(fallback, ((List) argCollValue).size());
		return fallback;
	}

	/**
	 * Named-call entry for the UDF family: UDFImpl takes the shaped lane (raw args + callShape, no
	 * values struct); anything else folds at the loader wall, where the interface only accepts a Struct.
	 */
	public static Object callWithNamedValues(PageContext pc, UDF fn, Collection.Key key, Object[] args, int callShape, boolean doIncludePath) throws PageException {
		if (fn instanceof UDFImpl) return ((UDFImpl) fn).callWithNamedValues(pc, key, args, callShape, doIncludePath);
		Struct born = toFunctionValues( pc, args, callShape );
		Object rtn = fn.callWithNamedValues( pc, key, born, doIncludePath );
		recycleValues( pc, born );
		return rtn;
	}


	/**
	 * Fold the caller's FunctionValueImpl[] into a values struct. When the call shape carries the
	 * safe bit, every literal name is distinct — blind batch fill. Otherwise setEL merge
	 * (last-write-wins on dups).
	 */
	public static Struct toFunctionValues( PageContext pc, Object[] args, int callShape ) throws ExpressionException {
		int cap = args.length;
		int argCollIdx = callShape & UDFImpl.CALLSHAPE_ARGCOLL_MASK;
		// bounds-guarded: ARGCOLL_IDX_UNKNOWN is non-NONE but indexes nothing - treat out-of-bounds as no argColl
		if ( argCollIdx != UDFImpl.CALLSHAPE_NONE && argCollIdx < args.length ) cap = capForArgColl( (FunctionValue) args[argCollIdx], cap );
		if ( ( callShape & UDFImpl.CALLSHAPE_SAFE ) != 0 ) return blindFill( pc, args, cap );
		return mergedFill( pc, args, 0, args.length, cap );
	}

	public static Struct toFunctionValues( Object[] args, int callShape ) throws ExpressionException {
		return toFunctionValues( null, args, callShape );
	}
	public static Struct toFunctionValues(Object[] args) throws ExpressionException {
		return toFunctionValues( args, UDFImpl.CALLSHAPE_NONE );
	}

	// pooled birth via the PC's ScopeFactory; null PC (legacy paths) allocates fresh
	private static StructImpl newValuesStruct( PageContext pc, int cap ) {
		if ( pc != null ) return ( (PageContextImpl) pc ).getScopeFactory().getValuesInstance( cap );
		return new StructImpl( StructImpl.TYPE_KV_LINKED, cap );
	}

	/** Return a toFunctionValues-born struct to the PC pool. Contract: callers recycle only toFunctionValues births - the pool drops null and a full pool. */
	public static void recycleValues( PageContext pc, Struct values ) {
		if ( pc != null && values instanceof StructImpl ) ( (PageContextImpl) pc ).getScopeFactory().recycleValues( (StructImpl) values );
	}

	/**
	 * Windowed setEL fold — the non-safe birth path and _CreateComponent's suffix-trim.
	 */
	public static Struct mergedFill( Object[] args, int offset, int len, int cap ) throws ExpressionException {
		return mergedFill( null, args, offset, len, cap );
	}

	private static Struct mergedFill( PageContext pc, Object[] args, int offset, int len, int cap ) throws ExpressionException {
		StructImpl sct = newValuesStruct( pc, cap );
		for ( int i = offset; i < offset + len; i++ ) {
			if ( args[i] instanceof FunctionValueImpl ) {
				FunctionValueImpl value = (FunctionValueImpl) args[i];
				sct.setEL( value.getNameAsKey(), value.getValue() );
			}
			else throw missingArgumentNameException( args, i, offset );
		}
		return sct;
	}

	/**
	 * Blind batch fill — the safe birth path. Every name is distinct by the compile-time tag.
	 */
	private static Struct blindFill( PageContext pc, Object[] args, int cap ) throws ExpressionException {
		StructImpl sct = newValuesStruct( pc, cap );
		StructImpl.Batch batch = sct.batch( cap );
		for ( int i = 0; i < args.length; i++ ) {
			if ( args[i] instanceof FunctionValueImpl ) {
				FunctionValueImpl value = (FunctionValueImpl) args[i];
				batch.put( value.getNameAsKey(), value.getValue() );
			}
			else throw missingArgumentNameException( args, i, 0 );
		}
		batch.commit();
		return sct;
	}

	private static ExpressionException missingArgumentNameException( Object[] args, int i, int offset ) {
		String valueStr;
		try {
			valueStr = args[i] != null ? args[i].toString() : "null";
		}
		catch (Exception e) {
			valueStr = args[i].getClass().getName();
		}
		if (valueStr.length() > 50) valueStr = valueStr.substring(0, 50) + "...";
		return new ExpressionException("Missing argument name, when using named parameters to a function, all parameters must be named. " + "Argument at position "
				+ (i - offset + 1) + " [" + valueStr + "] is missing a name. " + "Either name all arguments (e.g., argumentName=value) or use positional arguments only.");
	}

}
