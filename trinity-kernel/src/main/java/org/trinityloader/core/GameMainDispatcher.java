package org.trinityloader.core;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * Invokes the real game entrypoint (vanilla or NeoForge) from Trinity's
 * micro-kernel class loader, temporarily installing it as the thread context
 * class loader so game code and mods resolve types consistently.
 */
public final class GameMainDispatcher {
    private final ClassLoader classLoader;

    public GameMainDispatcher(ClassLoader classLoader) {
        this.classLoader = Objects.requireNonNull(classLoader, "classLoader must not be null");
    }

    public int dispatch(GameLaunchRequest request) throws GameLaunchException {
        Objects.requireNonNull(request, "request must not be null");

        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(classLoader);
            Class<?> mainClass = Class.forName(request.mainClass(), true, classLoader);
            Method main = mainClass.getMethod("main", String[].class);
            if (!Modifier.isStatic(main.getModifiers())) {
                throw new GameLaunchException(
                    "Game main method must be static: " + request.mainClass() + ".main(String[])");
            }
            main.invoke(null, (Object) request.programArgs().toArray(String[]::new));
            return 0;
        } catch (ClassNotFoundException e) {
            throw new GameLaunchException("Game main class not found: " + request.mainClass(), e);
        } catch (NoSuchMethodException e) {
            throw new GameLaunchException(
                "Game main class does not declare public static void main(String[]): " + request.mainClass(), e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new GameLaunchException("Game main class threw an exception: " + cause, cause);
        } catch (IllegalAccessException e) {
            throw new GameLaunchException("Cannot access game main method: " + request.mainClass(), e);
        } catch (LinkageError e) {
            throw new GameLaunchException("Failed to link game main class: " + request.mainClass(), e);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    public static boolean hasMainClass(ClassLoader classLoader, String className) {
        if (classLoader == null || className == null || className.isBlank()) {
            return false;
        }
        try {
            Class<?> clazz = Class.forName(className, false, classLoader);
            return clazz.getMethod("main", String[].class) != null;
        } catch (ClassNotFoundException | NoSuchMethodException | LinkageError e) {
            return false;
        }
    }
}
