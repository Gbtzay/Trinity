package net.fabricmc.fabric.api.event.registry;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Fabric API {@code RegistryEntryAddedCallback} shim backed by per-registry event instances.
 */
@FunctionalInterface
public interface RegistryEntryAddedCallback<T> {

    Map<Registry<?>, Event<?>> EVENTS = Collections.synchronizedMap(new IdentityHashMap<>());

    void onEntryAdded(int rawId, ResourceLocation id, T object);

    @SuppressWarnings("unchecked")
    static <T> Event<RegistryEntryAddedCallback<T>> event(Registry<T> registry) {
        Objects.requireNonNull(registry, "registry must not be null");
        return (Event<RegistryEntryAddedCallback<T>>) EVENTS.computeIfAbsent(registry, key ->
            EventFactory.createArrayBacked(RegistryEntryAddedCallback.class, callbacks -> (rawId, id, object) -> {
                for (RegistryEntryAddedCallback<Object> callback : callbacks) {
                    callback.onEntryAdded(rawId, id, object);
                }
            })
        );
    }

    static <T> void allEntries(Registry<T> registry, Consumer<Holder.Reference<T>> consumer) {
        Objects.requireNonNull(registry, "registry must not be null");
        Objects.requireNonNull(consumer, "consumer must not be null");
        registry.holders().forEach(consumer);
        event(registry).register((rawId, id, object) ->
            registry.getHolder(id).ifPresent(consumer)
        );
    }
}
