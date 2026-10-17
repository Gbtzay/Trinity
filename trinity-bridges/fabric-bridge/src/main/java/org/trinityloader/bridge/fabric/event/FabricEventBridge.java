package org.trinityloader.bridge.fabric.event;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Event bridge mediating between NeoForge event bus and Fabric callback events.
 * Provides thread-safe registration and dispatching for both named event hooks
 * and strongly-typed event objects.
 */
public class FabricEventBridge {
    private final Map<String, List<Consumer<Object>>> namedListeners = new ConcurrentHashMap<>();
    private final Map<Class<?>, List<Consumer<Object>>> typedListeners = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public <T> void register(String eventName, Consumer<T> listener) {
        Objects.requireNonNull(eventName, "eventName must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        namedListeners.computeIfAbsent(eventName, k -> new CopyOnWriteArrayList<>())
                      .add((Consumer<Object>) listener);
    }

    @SuppressWarnings("unchecked")
    public <T> void register(Class<T> eventType, Consumer<T> listener) {
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        typedListeners.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                      .add((Consumer<Object>) listener);
    }

    public void dispatch(String eventName, Object event) {
        Objects.requireNonNull(eventName, "eventName must not be null");
        List<Consumer<Object>> listeners = namedListeners.get(eventName);
        if (listeners != null) {
            for (Consumer<Object> listener : listeners) {
                listener.accept(event);
            }
        }
    }

    @SuppressWarnings("unchecked")
    public <T> void dispatch(T event) {
        Objects.requireNonNull(event, "event must not be null");
        Class<?> clazz = event.getClass();
        for (Map.Entry<Class<?>, List<Consumer<Object>>> entry : typedListeners.entrySet()) {
            if (entry.getKey().isAssignableFrom(clazz)) {
                for (Consumer<Object> listener : entry.getValue()) {
                    listener.accept(event);
                }
            }
        }
    }

    public int getListenerCount(String eventName) {
        List<Consumer<Object>> listeners = namedListeners.get(eventName);
        return listeners == null ? 0 : listeners.size();
    }

    public int getListenerCount(Class<?> eventType) {
        List<Consumer<Object>> listeners = typedListeners.get(eventType);
        return listeners == null ? 0 : listeners.size();
    }

    public void clear() {
        namedListeners.clear();
        typedListeners.clear();
    }
}
