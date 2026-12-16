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
package lucee.transformer.bytecode.expression.var;

import lucee.transformer.expression.Expression;
import lucee.transformer.expression.literal.LitString;
import lucee.transformer.expression.var.Argument;
import lucee.transformer.expression.var.Func;
import lucee.transformer.expression.var.Member;
import lucee.transformer.expression.var.NamedArgument;
import lucee.transformer.expression.var.NamedMember;
import lucee.transformer.expression.var.Variable;

import java.util.HashSet;
import java.util.Set;
public abstract class FunctionMember implements NamedMember, Member, Func {

	public static final int CALLSHAPE_ARGCOLL_MASK = 0x7FFF;
	public static final int CALLSHAPE_NONE = CALLSHAPE_ARGCOLL_MASK;
	public static final int CALLSHAPE_SAFE = 1 << 16;
	private Argument[] arguments = new Argument[0];
	private boolean _hasNamedArgs;
	private Variable parent;
	private boolean safeNavigated;
	private Expression safeNavigatedValue;
	private boolean optional;
	private Argument[] sourceArguments; // original arguments before evaluators modify them

	@Override
	public final void setParent(Variable parent) {
		this.parent = parent;
	}

	@Override
	public final Variable getParent() {
		return parent;
	}

	@Override
	public void addArgument(Argument argument) {
		if (argument instanceof NamedArgument) _hasNamedArgs = true;
		Argument[] tmp = new Argument[arguments.length + 1];
		for (int i = 0; i < arguments.length; i++) {
			tmp[i] = arguments[i];
		}
		tmp[arguments.length] = argument;
		arguments = tmp;
	}

	/**
	 * @return the arguments
	 */
	public Argument[] getArguments() {
		return arguments;
	}

	public void setArguments(Argument[] arguments) {
		this.arguments = arguments;
		for (Argument arg: arguments) {
			if (arg instanceof NamedArgument) {
				_hasNamedArgs = true;
				break;
			}
		}
	}

	public boolean hasNamedArgs() {
		return _hasNamedArgs;
	}

	@Override
	public void setSafeNavigated(boolean safeNavigated) {
		this.safeNavigated = safeNavigated;
	}

	@Override
	public boolean getSafeNavigated() {
		return this.safeNavigated;
	}

	@Override
	public void setSafeNavigatedValue(Expression safeNavigatedValue) {
		this.safeNavigatedValue = safeNavigatedValue;
	}

	@Override
	public Expression getSafeNavigatedValue() {
		return safeNavigatedValue;
	}

	/**
	 * Snapshots the current arguments as the source arguments.
	 * This should be called after parsing but before evaluators modify arguments.
	 */
	public void snapshotSourceArguments() {
		if (sourceArguments == null && arguments.length > 0) {
			sourceArguments = arguments.clone();
			// Also snapshot each argument's value in case evaluators modify via setValue()
			for (Argument arg : sourceArguments) {
				if (arg instanceof ArgumentImpl) {
					((ArgumentImpl) arg).snapshotSourceValue();
				}
			}
		}
	}

	/**
	 * Returns the source arguments (original arguments before evaluator modifications).
	 * If no snapshot was taken, returns the current arguments.
	 */
	public Argument[] getSourceArguments() {
		return sourceArguments != null ? sourceArguments : arguments;
	}

	@Override
	public void setOptional(boolean optional) {
		this.optional = optional;
	}

	@Override
	public boolean isOptional() {
		return optional;
	}

	/**
	 * Returns the call shape: bits 0-15 = argCollIdx (0-based, 0x7FFF = none), bit 16 = safe.
	 * Safe means all literal named-arg argument names are distinct and no dynamic names exist.
	 * The dup detection falls out of the same walk that finds argumentCollection.
	 */
	public int getCallShape() {
		// first argumentCollection wins, matching the runtime sniff
		if (!_hasNamedArgs) return CALLSHAPE_NONE;
		int argCollIdx = -1;
		boolean safe = true;
		Set<String> seen = null;
		for (int i = 0; i < arguments.length; i++) {
			Argument arg = arguments[i];
			if (arg instanceof NamedArgument) {
				Expression name = ((NamedArgument) arg).getName();
				if (name instanceof LitString) {
					String s = ((LitString) name).getString();
					if ("argumentCollection".equalsIgnoreCase(s)) {
						if (argCollIdx == -1) argCollIdx = i;
					} else {
						if (seen == null) seen = new HashSet<>();
						if (!seen.add(s.toLowerCase())) safe = false;
					}
				} else {
					safe = false;
				}
			}
		}
		return (argCollIdx & CALLSHAPE_ARGCOLL_MASK) | (safe ? CALLSHAPE_SAFE : 0);
	}
}
