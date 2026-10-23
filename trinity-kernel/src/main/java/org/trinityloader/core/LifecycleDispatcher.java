package org.trinityloader.core;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Ordered lifecycle event bus. Listeners are registered per {@link TrinityPhase}
 * and invoked in registration order when the phase is fired.
 */
public final class LifecycleDispatcher {
    private final Map<TrinityPhase, CopyOnWriteArrayList<Consumer<LifecycleContext>>> listeners =
        new EnumMap<>(TrinityPhase.class);
    private final Map<TrinityPhase, AtomicInteger> fireCounts = new EnumMap<>(TrinityPhase.class);

    public LifecycleDispatcher() {
        for (TrinityPhase phase : TrinityPhase.values()) {
            listeners.put(phase, new CopyOnWriteArrayList<>());
            fireCounts.put(phase, new AtomicInteger());
        }
    }

    public void register(TrinityPhase phase, Consumer<LifecycleContext> listener) {
        Objects.requireNonNull(phase, "phase must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        listeners.get(phase).add(listener);
    }

    public void fire(TrinityPhase phase, LifecycleContext context) {
        Objects.requireNonNull(phase, "phase must not be null");
        Objects.requireNonNull(context, "context must not be null");
        fireCounts.get(phase).incrementAndGet();
        for (Consumer<LifecycleContext> listener : listeners.get(phase)) {
            try {
                listener.accept(context);
            } catch (RuntimeException e) {
                throw new IllegalStateException(
                    "Lifecycle listener failed during " + phase, e);
            }
        }
    }

    public int listenerCount(TrinityPhase phase) {
        List<Consumer<LifecycleContext>> phaseListeners = listeners.get(phase);
        return phaseListeners == null ? 0 : phaseListeners.size();
    }

    public int fireCount(TrinityPhase phase) {
        AtomicInteger count = fireCounts.get(phase);
        return count == null ? 0 : count.get();
    }

    public void clear() {
        listeners.values().forEach(List::clear);
        fireCounts.values().forEach(count -> count.set(0));
    }
}
