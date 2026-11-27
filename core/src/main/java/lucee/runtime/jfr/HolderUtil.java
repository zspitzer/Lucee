package lucee.runtime.jfr;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Gate for HolderEvent / HolderCallerEvent. SPIKE ONLY - delete before commit.
 *
 * The gate is the cached one from LDEV-6969, so an unarmed build costs a volatile read per site.
 * Do not quote allocation or CPU numbers from a jar recording these events.
 */
public final class HolderUtil {

	/** Sampled: one HolderEvent per SAMPLE operations. Counts read as ratios, not absolutes. */
	public static final int SAMPLE = 32;

	private static final AtomicLong EVENTS = new AtomicLong();

	private HolderUtil() {}

	public static void scan( String kind, String site, int cap, int newCap, int count, int floor, boolean published ) {
		if ( !JfrUtil.isEnabled() ) return;
		if ( EVENTS.incrementAndGet() % SAMPLE != 0 ) return;

		HolderEvent e = new HolderEvent();
		e.kind = kind;
		e.site = site;
		e.cap = cap;
		e.newCap = newCap;
		e.count = count;
		e.floor = floor;
		e.published = published;
		e.commit();
	}
}
