package net.renan.photonplugin.ui.browser.watch;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class MutationGate {

    private static final long ECHO_GRACE_NANOS = TimeUnit.MILLISECONDS.toNanos(800L);

    private final AtomicInteger active = new AtomicInteger();
    private volatile long suppressUntilNanos = System.nanoTime();

    public void begin() {
        active.incrementAndGet();
    }

    // Keeps the gate closed for a moment after the last mutation so the watcher's echo events get ignored.
    public void end() {
        if (active.updateAndGet(count -> Math.max(0, count - 1)) == 0) {
            suppressUntilNanos = System.nanoTime() + ECHO_GRACE_NANOS;
        }
    }

    public boolean isSuppressed() {
        return active.get() > 0 || System.nanoTime() - suppressUntilNanos < 0;
    }
}