package net.fabricmc.fabric.api.event;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Trinity shim of Fabric API's {@code EventFactory}: array-backed events whose
 * invoker is rebuilt eagerly after each registration (matching the real API,
 * where {@code invoker()} is a final field read).
 */
public final class EventFactory {
    private EventFactory() {}

    public static <T> Event<T> createArrayBacked(Class<? super T> type, Function<T[], T> invokerFactory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(invokerFactory, "invokerFactory must not be null");
        return new ArrayBackedEvent<>(type, invokerFactory, null);
    }

    /** Overload with an empty-state default invoker, as in the real Fabric API. */
    public static <T> Event<T> createArrayBacked(Class<? super T> type, T emptyInvoker,
                                                 Function<T[], T> invokerFactory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(invokerFactory, "invokerFactory must not be null");
        return new ArrayBackedEvent<>(type, invokerFactory, emptyInvoker);
    }

    /** Phase-ordered variant; the shim preserves registration order instead. */
    public static <T> Event<T> createWithPhases(Class<? super T> type,
                                                Function<T[], T> invokerFactory,
                                                net.minecraft.resources.ResourceLocation... phases) {
        return createArrayBacked(type, invokerFactory);
    }

    public static String getHandlerName(Object handler) {
        return handler.getClass().getName();
    }

    public static boolean isProfilingEnabled() {
        return false;
    }

    public static void invalidate() {
        // The shim rebuilds invokers eagerly; nothing to invalidate.
    }

    private static final class ArrayBackedEvent<T> extends Event<T> {
        private final Class<? super T> elementType;
        private final List<T> listeners = new CopyOnWriteArrayList<>();
        private final Function<T[], T> invokerFactory;
        private final T emptyInvoker;

        private ArrayBackedEvent(Class<? super T> elementType, Function<T[], T> invokerFactory,
                                 T emptyInvoker) {
            this.elementType = elementType;
            this.invokerFactory = invokerFactory;
            this.emptyInvoker = emptyInvoker;
            rebuildInvoker();
        }

        @Override
        public void register(T listener) {
            listeners.add(Objects.requireNonNull(listener, "listener must not be null"));
            rebuildInvoker();
        }

        @SuppressWarnings("unchecked")
        private void rebuildInvoker() {
            if (listeners.isEmpty() && emptyInvoker != null) {
                invoker = emptyInvoker;
                return;
            }
            // Typed array: the invoker factory casts it to the callback type.
            T[] array = (T[]) java.lang.reflect.Array.newInstance(elementType, listeners.size());
            array = listeners.toArray(array);
            invoker = invokerFactory.apply(array);
        }
    }
}
