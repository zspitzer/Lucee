package lucee.runtime.functions.struct;

import lucee.runtime.PageContext;
import lucee.runtime.exp.FunctionException;
import lucee.runtime.exp.PageException;
import lucee.runtime.ext.function.BIF;
import lucee.runtime.op.Caster;
import lucee.runtime.type.Struct;
import lucee.runtime.type.util.StructUtil;

public final class StructIsOrdered extends BIF {

	private static final long serialVersionUID = -3364208235432316405L;

	public static boolean call(PageContext pc, Struct struct) {
		return isOrdered(struct);
	}

	public static boolean isOrdered(Struct struct) {
		return StructUtil.isOrdered(struct);
	}

	@Override
	public Object invoke(PageContext pc, Object[] args) throws PageException {
		if (args.length == 1) return call(pc, Caster.toStruct(args[0]));
		throw new FunctionException(pc, "StructIsOrdered", 1, 1, args.length);
	}
}
