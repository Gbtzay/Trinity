package org.trinityloader.core;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Registry of fault-isolated degradations across Trinity's Fabric shim layer:
 * entrypoints and event listeners that hit {@link LinkageError} because the
 * shim surface does not yet provide what they reference. Recording these
 * turns silent degradation into an actionable acceptance artifact instead of
 * a crashed (or quietly hollowed-out) launch.
 */
public final class TrinityDegradations {
    private static final AtomicInteger COUNT = new AtomicInteger();
    private static final Queue<String> DETAILS = new ConcurrentLinkedQueue<>();

    private TrinityDegradations() {}

    /** Records one isolated failure, reduced to its root cause. */
    public static void record(String where, Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        COUNT.incrementAndGet();
        DETAILS.add(where + " :: " + root);
    }

    /** @return how many isolated failures were recorded so far. */
    public static int count() {
        return COUNT.get();
    }

    /** @return immutable snapshot of the recorded failure descriptions. */
    public static List<String> details() {
        return List.copyOf(DETAILS);
    }

    /** Clears the registry (used by tests). */
    public static void reset() {
        COUNT.set(0);
        DETAILS.clear();
    }
}
