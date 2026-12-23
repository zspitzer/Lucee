package lucee.runtime.java;

import lucee.runtime.Component;

/**
 * Implemented by a generated proxy that wraps a component, so the runtime can unwrap back to the
 * inner component (identity, conversions).
 */
public interface ComponentProxy {

	Component getComponent();
}
