package net.fabricmc.loader.api;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/**
 * Trinity shim of Fabric API's {@code ObjectShare}.
 */
public interface ObjectShare {
    Object get(String key);

    void whenAvailable(String key, BiConsumer<String, Object> callback);

    Object put(String key, Object value);

    Object putIfAbsent(String key, Object value);

    Object remove(String key);

    static ObjectShare empty() {
        return new ObjectShare() {
            private final Map<String, Object> values = new ConcurrentHashMap<>();
            private final CopyOnWriteArrayList<BiConsumer<String, Object>> listeners =
                new CopyOnWriteArrayList<>();

            @Override
            public Object get(String key) {
                return values.get(key);
            }

            @Override
            public void whenAvailable(String key, BiConsumer<String, Object> callback) {
                Object existing = values.get(key);
                if (existing != null) {
                    callback.accept(key, existing);
                } else {
                    listeners.add((k, v) -> {
                        if (k.equals(key)) {
                            callback.accept(k, v);
                        }
                    });
                }
            }

            @Override
            public Object put(String key, Object value) {
                Object previous = values.put(key, value);
                for (BiConsumer<String, Object> listener : listeners) {
                    listener.accept(key, value);
                }
                return previous;
            }

            @Override
            public Object putIfAbsent(String key, Object value) {
                Object previous = values.putIfAbsent(key, value);
                if (previous == null) {
                    for (BiConsumer<String, Object> listener : listeners) {
                        listener.accept(key, value);
                    }
                }
                return previous;
            }

            @Override
            public Object remove(String key) {
                return values.remove(key);
            }
        };
    }
}
