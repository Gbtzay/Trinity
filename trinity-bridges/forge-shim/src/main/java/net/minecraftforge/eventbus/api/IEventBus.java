package net.minecraftforge.eventbus.api;

import java.util.List;

/** Minimal Forge IEventBus shim supporting @SubscribeEvent listener registration and dispatch. */
public interface IEventBus {
    void register(Object target);

    void unregister(Object target);

    boolean post(Object event);

    List<Object> registeredListeners();
}
