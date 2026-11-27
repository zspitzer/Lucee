package lucee.runtime.jfr;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Gate for ScopePoolEvent / ScopePoolCallerEvent. SPIKE ONLY - delete before commit.
 *
 * The gate is the cached one from LDEV-6969, so an unarmed build costs a volatile read per site.
 * Do not quote allocation or CPU numbers from a jar recording these events.
 */
public final class ScopePoolUtil {

	/** Sampled: one ScopePoolEvent per SAMPLE operations. Counts read as ratios, not absolutes. */
	public static final int SAMPLE = 32;

	private static final AtomicLong EVENTS = new AtomicLong();

	private ScopePoolUtil() {}

	public static void scan( String site, String kind, boolean pooled, int poolSize, int poolCap, int hint, int reject ) {
		if ( !JfrUtil.isEnabled() ) return;
		if ( EVENTS.incrementAndGet() % SAMPLE != 0 ) return;
		ScopePoolEvent e = new ScopePoolEvent();
		e.site = site;
		e.kind = kind;
		e.pooled = pooled;
		e.poolSize = poolSize;
		e.poolCap = poolCap;
		e.hint = hint;
		e.reject = reject;
		e.commit();
	}
}
