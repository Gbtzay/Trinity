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
    private static final AtomicInteger OPTIONAL_COUNT = new AtomicInteger();
    private static final Queue<String> OPTIONAL_DETAILS = new ConcurrentLinkedQueue<>();

    private static final List<String> OPTIONAL_INTEGRATION_MARKERS = List.of(
        "mezz/jei/",
        "mezz.jei.",
        "me/shedaniel/autoconfig/",
        "me.shedaniel.autoconfig.",
        "me/shedaniel/clothconfig/",
        "me.shedaniel.clothconfig.",
        "me/shedaniel/rei/",
        "me.shedaniel.rei.",
        "com/terraformersmc/modmenu/",
        "com.terraformersmc.modmenu.",
        "dev/emi/emi/",
        "dev.emi.emi."
    );

    private TrinityDegradations() {}

    /** Records one isolated failure, reduced to its root cause. */
    public static void record(String where, Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String entry = where + " :: " + root;
        if (isOptionalIntegrationAbsence(entry, root)) {
            OPTIONAL_COUNT.incrementAndGet();
            OPTIONAL_DETAILS.add(entry);
            return;
        }
        COUNT.incrementAndGet();
        DETAILS.add(entry);
    }

    private static boolean isOptionalIntegrationAbsence(String entry, Throwable root) {
        boolean missingType = root instanceof ClassNotFoundException
            || root instanceof NoClassDefFoundError
            || root instanceof java.util.NoSuchElementException;
        if (!missingType) {
            return false;
        }
        for (String marker : OPTIONAL_INTEGRATION_MARKERS) {
            if (entry.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** @return how many isolated failures were recorded so far. */
    public static int count() {
        return COUNT.get();
    }

    /** @return immutable snapshot of the recorded failure descriptions. */
    public static List<String> details() {
        return List.copyOf(DETAILS);
    }

    /** @return how many optional third-party integrations were skipped because the optional mod is absent. */
    public static int optionalCount() {
        return OPTIONAL_COUNT.get();
    }

    /** @return immutable snapshot of skipped optional integration descriptions. */
    public static List<String> optionalDetails() {
        return List.copyOf(OPTIONAL_DETAILS);
    }

    /** Clears the registry (used by tests). */
    public static void reset() {
        COUNT.set(0);
        DETAILS.clear();
        OPTIONAL_COUNT.set(0);
        OPTIONAL_DETAILS.clear();
    }
}
