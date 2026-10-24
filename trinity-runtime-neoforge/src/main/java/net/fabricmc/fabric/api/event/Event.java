package net.fabricmc.fabric.api.event;

import net.minecraft.resources.ResourceLocation;

/**
 * Trinity shim of Fabric API's {@code Event}. The real Fabric API class is an
 * abstract class (not an interface), so mods invoke {@link #invoker()} with
 * {@code invokevirtual}; the shim must keep that shape.
 */
public abstract class Event<T> {
    public static final ResourceLocation DEFAULT_PHASE =
        ResourceLocation.fromNamespaceAndPath("fabric", "default");

    protected volatile T invoker;

    public final T invoker() {
        return invoker;
    }

    public abstract void register(T listener);

    public void register(ResourceLocation phase, T listener) {
        register(listener);
    }

    public void addPhaseOrdering(ResourceLocation firstPhase, ResourceLocation secondPhase) {
        // Phase ordering not modelled by the shim; listeners run in registration order.
    }
}
