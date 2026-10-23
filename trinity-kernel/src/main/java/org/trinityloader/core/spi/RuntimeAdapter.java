package org.trinityloader.core.spi;

import org.trinityloader.core.BootstrapResult;
import org.trinityloader.core.LifecycleContext;
import org.trinityloader.core.TrinityPhase;

/**
 * Bridge between Trinity's bootstrap pipeline and a concrete modding runtime
 * (for example NeoForge). Adapters are discovered with {@code ServiceLoader}
 * from the launcher classpath, or registered explicitly on
 * {@link org.trinityloader.core.TrinityBootstrap}.
 */
public interface RuntimeAdapter extends AutoCloseable {

    String id();

    /** Whether the host runtime this adapter targets is present. */
    boolean isAvailable();

    /**
     * Receives the prepared bootstrap result (discovery, remapping and class
     * loader already done; Fabric entrypoints not yet initialized). The adapter
     * is expected to drive the remaining lifecycle phases from the host
     * runtime's own events.
     */
    void attach(BootstrapResult result);

    /** Optional callback for lifecycle phases fired by the host runtime. */
    default void onPhase(TrinityPhase phase, LifecycleContext context) {}

    @Override
    default void close() {}
}
