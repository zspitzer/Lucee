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
package lucee.transformer.bytecode.expression.var;

import org.objectweb.asm.Type;

import lucee.runtime.type.Struct;
import lucee.runtime.type.scope.Scope;
import lucee.transformer.TransformerException;
import lucee.transformer.bytecode.BytecodeContext;
import lucee.transformer.bytecode.expression.ExpressionBase;
import lucee.transformer.cast.Cast;
import lucee.transformer.expression.Expression;
import lucee.transformer.expression.var.Argument;
import lucee.transformer.expression.var.Variable;

public class ArgumentImpl extends ExpressionBase implements Argument {

	private Expression raw;
	private String type;
	private Expression sourceRaw;

	public ArgumentImpl(Expression value, String type) {
		super(value.getFactory(), value.getStart(), value.getEnd());
		this.raw = value;// Cast.toExpression(value,type);
		this.type = type;
	}

	/**
	 * @return the value
	 */
	@Override
	public Expression getValue() {
		return raw.getFactory().toExpression(raw, type);
	}

	/**
	 * return the uncasted value
	 * 
	 * @return
	 */
	@Override
	public Expression getRawValue() {
		return raw;
	}

	@Override
	public void setValue(Expression value, String type) {
		this.raw = value;
		this.type = type;

	}

	/**
	 *
	 * @see lucee.transformer.bytecode.expression.ExpressionBase#_writeOut(lucee.transformer.bytecode.BytecodeContext,
	 *      int)
	 */
	@Override
	public Type _writeOut(BytecodeContext bc, int mode) throws TransformerException {
		return ((ExpressionBase) getValue()).writeOutAsType(bc, mode);
	}

	public Type writeOutValue(BytecodeContext bc, int mode, boolean receiver) throws TransformerException {
		if (receiver) noBindReceiver(raw);
		return writeOutValue(bc, mode);
	}

	public Type writeOutValue(BytecodeContext bc, int mode) throws TransformerException {
		bc.visitLine(getStart());
		Type t = ((ExpressionBase) getValue()).writeOutAsType(bc, mode);
		bc.visitLine(getEnd());
		return t;
	}

	/**
	 * The member-position argument of a function is the receiver, and the member form has always written
	 * that receiver out unbound (TypeScope.METHODS), so a bare scope in that position is only read, never
	 * retained, and does not need binding (LDEV-7039).
	 */
	static void noBindReceiver(Expression value) {
		if (value == null) return;
		while (value instanceof Cast)
			value = ((Cast) value).getExpr();
		if (!(value instanceof Variable)) return;
		Variable var = (Variable) value;
		if (var.getCount() != 0) return;
		switch (var.getScope()) {
		case Scope.SCOPE_ARGUMENTS:
		case Scope.SCOPE_LOCAL:
			var.setAsCollection(Boolean.TRUE);
		}
	}

	/**
	 * @return the type
	 */
	@Override
	public String getStringType() {
		return type;
	}

	@Override
	public void dump(Struct sct) {
		getSourceRawValue().dump(sct);
	}

	public void snapshotSourceValue() { 
		if (sourceRaw == null) sourceRaw = raw; 
	}

	public Expression getSourceRawValue() { 
		return sourceRaw != null ? sourceRaw : raw; 
	}

}