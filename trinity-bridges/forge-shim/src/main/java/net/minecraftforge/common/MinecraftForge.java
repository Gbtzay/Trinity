package net.minecraftforge.common;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/** Minimal MinecraftForge shim providing EVENT_BUS and config screen registration. */
public final class MinecraftForge {
    public static final IEventBus EVENT_BUS = new SimpleForgeEventBus();
    private static final List<Function<?, ?>> CONFIG_SCREENS = new CopyOnWriteArrayList<>();

    private MinecraftForge() {}

    public static <T, R> void registerConfigScreen(Function<T, R> factory) {
        if (factory != null) {
            CONFIG_SCREENS.add(factory);
        }
    }

    public static List<Function<?, ?>> registeredConfigScreens() {
        return List.copyOf(CONFIG_SCREENS);
    }

    private static final class SimpleForgeEventBus implements IEventBus {
        private final List<Object> targets = new CopyOnWriteArrayList<>();
        private final List<Listener> listeners = new CopyOnWriteArrayList<>();

        @Override
        public void register(Object target) {
            if (target == null) {
                return;
            }
            targets.add(target);
            Class<?> type = target instanceof Class<?> c ? c : target.getClass();
            Object instance = target instanceof Class<?> ? null : target;
            for (Method method : type.getDeclaredMethods()) {
                if (method.isAnnotationPresent(SubscribeEvent.class) && method.getParameterCount() == 1) {
                    method.setAccessible(true);
                    listeners.add(new Listener(target, instance, method, method.getParameterTypes()[0]));
                }
            }
        }

        @Override
        public void unregister(Object target) {
            targets.remove(target);
            listeners.removeIf(l -> l.target == target);
        }

        @Override
        public boolean post(Object event) {
            if (event == null) {
                return false;
            }
            for (Listener listener : new ArrayList<>(listeners)) {
                if (listener.eventType.isInstance(event)) {
                    try {
                        listener.method.invoke(listener.instance, event);
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException("Forge event listener failed: " + listener.method, e);
                    }
                }
            }
            return false;
        }

        @Override
        public List<Object> registeredListeners() {
            return List.copyOf(targets);
        }

        private record Listener(Object target, Object instance, Method method, Class<?> eventType) {}
    }
}
