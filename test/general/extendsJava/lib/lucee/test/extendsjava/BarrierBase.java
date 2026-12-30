package lucee.test.extendsjava;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class BarrierBase {

	private static volatile CountDownLatch gate;

	public static void setGate(CountDownLatch latch) {
		gate = latch;
	}

	public BarrierBase() {
		CountDownLatch g = gate;
		if (g != null) {
			g.countDown();
			try {
				g.await(150, TimeUnit.MILLISECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}
}
