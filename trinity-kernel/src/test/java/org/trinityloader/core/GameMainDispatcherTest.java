package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.junit.jupiter.api.Test;

import java.net.URL;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class GameMainDispatcherTest {

    static final List<String> RECORDED_ARGS = new CopyOnWriteArrayList<>();

    public static class FakeMain {
        public static void main(String[] args) {
            RECORDED_ARGS.clear();
            RECORDED_ARGS.addAll(List.of(args));
        }
    }

    public static class ThrowingMain {
        public static void main(String[] args) {
            throw new IllegalStateException("game boom");
        }
    }

    public static class MissingMainMethod {
    }

    private static TrinityClassLoader newClassLoader() {
        return new TrinityClassLoader(new URL[0], GameMainDispatcherTest.class.getClassLoader());
    }

    @Test
    void testDispatchesArgumentsAndRestoresContextClassLoader() throws Exception {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        TrinityClassLoader classLoader = newClassLoader();

        int exitCode = new GameMainDispatcher(classLoader).dispatch(new GameLaunchRequest(
            FakeMain.class.getName(),
            List.of("--username", "Dev", "--gameDir", "run"),
            EnvType.CLIENT,
            Path.of("run")));

        assertThat(exitCode).isZero();
        assertThat(RECORDED_ARGS).containsExactly("--username", "Dev", "--gameDir", "run");
        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(previous);
    }

    @Test
    void testMissingMainClassIsReported() {
        GameMainDispatcher dispatcher = new GameMainDispatcher(newClassLoader());

        assertThatThrownBy(() -> dispatcher.dispatch(new GameLaunchRequest(
            "com.example.DoesNotExist", List.of(), EnvType.CLIENT, Path.of("."))))
            .isInstanceOf(GameLaunchException.class)
            .hasMessageContaining("not found");
    }

    @Test
    void testMissingMainMethodIsReported() {
        GameMainDispatcher dispatcher = new GameMainDispatcher(newClassLoader());

        assertThatThrownBy(() -> dispatcher.dispatch(new GameLaunchRequest(
            MissingMainMethod.class.getName(), List.of(), EnvType.CLIENT, Path.of("."))))
            .isInstanceOf(GameLaunchException.class)
            .hasMessageContaining("main(String[])");
    }

    @Test
    void testGameExceptionIsWrappedAndContextClassLoaderRestored() {
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        GameMainDispatcher dispatcher = new GameMainDispatcher(newClassLoader());

        assertThatThrownBy(() -> dispatcher.dispatch(new GameLaunchRequest(
            ThrowingMain.class.getName(), List.of(), EnvType.SERVER, Path.of("."))))
            .isInstanceOf(GameLaunchException.class)
            .hasMessageContaining("game boom")
            .hasCauseInstanceOf(IllegalStateException.class);

        assertThat(Thread.currentThread().getContextClassLoader()).isSameAs(previous);
    }

    @Test
    void testHasMainClassProbe() {
        TrinityClassLoader classLoader = newClassLoader();

        assertThat(GameMainDispatcher.hasMainClass(classLoader, FakeMain.class.getName())).isTrue();
        assertThat(GameMainDispatcher.hasMainClass(classLoader, MissingMainMethod.class.getName())).isFalse();
        assertThat(GameMainDispatcher.hasMainClass(classLoader, "com.example.DoesNotExist")).isFalse();
        assertThat(GameMainDispatcher.hasMainClass(classLoader, null)).isFalse();
    }

    @Test
    void testNullValidation() {
        assertThatThrownBy(() -> new GameMainDispatcher(null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GameMainDispatcher(newClassLoader()).dispatch(null))
            .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GameLaunchRequest(" ", List.of(), EnvType.CLIENT, Path.of(".")))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
