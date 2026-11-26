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
package lucee.runtime.type.scope;

import java.util.Iterator;
import java.util.Map;

import lucee.commons.io.SystemUtil;
import lucee.runtime.PageContext;
import lucee.runtime.engine.ThreadLocalPageContext;
import lucee.runtime.exp.PageException;
import lucee.runtime.op.Caster;
import lucee.runtime.type.Collection;
import lucee.runtime.type.StructImpl;

public final class LocalImpl extends ScopeSupport implements Scope, Local {

	private static final long serialVersionUID = -7155406303949924403L;
	private boolean bind;
	private static int localInitialCapacity;

	static {
		localInitialCapacity = Caster.toIntValue(SystemUtil.getSystemPropOrEnvVar("lucee.scope.local.capacity", "16"), 16);
	}

	public LocalImpl() {
		// local is unordered: a declaration-order scope would leak pairs into a for-in the writer never declared
		super("local", Scope.SCOPE_LOCAL,
				StructImpl.KV_BACKEND ? StructImpl.TYPE_KV : StructImpl.TYPE_REGULAR, localInitialCapacity);
	}


	@Override
	public void release(PageContext pc) {
		// Let parent handle isInit and the backing storage
		super.release(pc);
	}

	@Override
	public boolean isBind() {
		return bind;
	}

	@Override
	public void setBind(boolean bind) {
		if (bind) {
			// a bound scope must be safe to publish, and publishing the holder allocates nothing
			makeSynchronized();
		}
		this.bind = bind;
	}

	// Override key methods to use array storage
	@Override
	public Object g(Collection.Key key, Object defaultValue) {
		return super.g( key, defaultValue );
	}

	@Override
	public Object g(Collection.Key key) throws PageException {
		return super.g( key );
	}

	@Override
	public Object get(Collection.Key key, Object defaultValue) {
		return super.get( ThreadLocalPageContext.get(), key, defaultValue );
	}

	@Override
	public Object get(Collection.Key key) throws PageException {
		return super.get( ThreadLocalPageContext.get(), key );
	}

	@Override
	public Object get(PageContext pc, Collection.Key key, Object defaultValue) {
		return super.get( pc, key, defaultValue );
	}

	@Override
	public Object get(PageContext pc, Collection.Key key) throws PageException {
		return super.get( pc, key );
	}

	@Override
	public Object set(Collection.Key key, Object value) throws PageException {
		return super.set( key, value );
	}

	@Override
	public Object setEL(Collection.Key key, Object value) {
		return super.setEL( key, value );
	}

	@Override
	public int size() {
		return super.size();
	}

	@Override
	public Collection.Key[] keys() {
		return super.keys();
	}

	@Override
	public Iterator<Collection.Key> keyIterator() {
		return super.keyIterator();
	}

	@Override
	public Iterator<Object> valueIterator() {
		return super.valueIterator();
	}

	@Override
	public Iterator<Map.Entry<Collection.Key, Object>> entryIterator() {
		return super.entryIterator();
	}

	@Override
	public boolean containsKey(Collection.Key key) {
		return super.containsKey( key );
	}

	@Override
	public boolean containsKey(PageContext pc, Collection.Key key) {
		return super.containsKey( pc, key );
	}

	@Override
	public Object remove(Collection.Key key) throws PageException {
		return super.remove( key );
	}

	@Override
	public Object remove(Collection.Key key, Object defaultValue) {
		return super.remove( key, defaultValue );
	}

	@Override
	public Object removeEL(Collection.Key key) {
		return super.removeEL( key );
	}

	@Override
	public void clear() {
		super.clear();
	}
}