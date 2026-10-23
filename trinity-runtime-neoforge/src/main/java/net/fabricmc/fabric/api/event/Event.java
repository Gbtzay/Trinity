package net.fabricmc.fabric.api.event;

/**
 * Trinity shim of Fabric API's {@code Event}. Registration order is preserved:
 * listeners are invoked in the order they registered.
 */
public interface Event<T> {
    void register(T listener);

    T invoker();
}
