package net.fabricmc.fabric.api.event;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * Trinity shim of Fabric API's {@code EventFactory}: array-backed events whose
 * invoker is rebuilt lazily after each registration.
 */
public final class EventFactory {
    private EventFactory() {}

    public static <T> Event<T> createArrayBacked(Class<? super T> type, Function<T[], T> invokerFactory) {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(invokerFactory, "invokerFactory must not be null");
        return new ArrayBackedEvent<>(type, invokerFactory);
    }

    private static final class ArrayBackedEvent<T> implements Event<T> {
        private final Class<? super T> elementType;
        private final List<T> listeners = new CopyOnWriteArrayList<>();
        private final Function<T[], T> invokerFactory;
        private volatile T currentInvoker;

        private ArrayBackedEvent(Class<? super T> elementType, Function<T[], T> invokerFactory) {
            this.elementType = elementType;
            this.invokerFactory = invokerFactory;
        }

        @Override
        public void register(T listener) {
            listeners.add(Objects.requireNonNull(listener, "listener must not be null"));
            currentInvoker = null;
        }

        @SuppressWarnings("unchecked")
        @Override
        public T invoker() {
            T snapshot = currentInvoker;
            if (snapshot == null) {
                synchronized (this) {
                    if (currentInvoker == null) {
                        // Typed array: the invoker factory casts it to the callback type.
                        T[] array = (T[]) java.lang.reflect.Array.newInstance(elementType, listeners.size());
                        array = listeners.toArray(array);
                        currentInvoker = invokerFactory.apply(array);
                    }
                    snapshot = currentInvoker;
                }
            }
            return snapshot;
        }
    }
}
