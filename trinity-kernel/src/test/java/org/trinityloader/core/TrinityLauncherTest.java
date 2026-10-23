package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

public class TrinityLauncherTest {
    static final List<String> DISPATCHED_ARGS = new CopyOnWriteArrayList<>();

    public static class FakeGameMain {
        public static void main(String[] args) {
            DISPATCHED_ARGS.clear();
            DISPATCHED_ARGS.addAll(List.of(args));
        }
    }

    @Test
    void testRunDispatchesGameMainClass(@TempDir Path gameDir) throws Exception {
        DISPATCHED_ARGS.clear();
        int exitCode = TrinityLauncher.run(
            gameDir,
            EnvType.CLIENT,
            FakeGameMain.class.getName(),
            List.of("--demo", "1"),
            "1.0.0",
            "1.21.1",
            false);

        assertThat(exitCode).isZero();
        assertThat(DISPATCHED_ARGS).containsExactly("--demo", "1");
    }

    @Test
    void testRunWithoutMainClassIsDryRun(@TempDir Path gameDir) throws Exception {
        DISPATCHED_ARGS.clear();
        int exitCode = TrinityLauncher.run(
            gameDir, EnvType.SERVER, null, List.of(), "1.0.0", "1.21.1", false);

        assertThat(exitCode).isZero();
        assertThat(DISPATCHED_ARGS).isEmpty();
    }

    @Test
    void testCleanCacheRemovesIndex(@TempDir Path gameDir) throws Exception {
        Path cacheDir = gameDir.resolve(".trinity").resolve("cache");
        Files.createDirectories(cacheDir);
        Files.writeString(cacheDir.resolve("index.json"), "{\"trinityVersion\":\"1.0.0\",\"entries\":{}}");
        assertThat(cacheDir.resolve("index.json")).exists();

        TrinityLauncher.run(gameDir, EnvType.CLIENT, null, List.of(), "1.0.0", "1.21.1", true);

        assertThat(cacheDir.resolve("index.json")).doesNotExist();
    }
}
