package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.doctor.CrashReportAnalyzer;
import org.trinityloader.doctor.DiagnosticResult;
import org.trinityloader.remapper.cache.RemapCacheManager;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Trinity's launcher entrypoint. Parses Trinity arguments, runs the bootstrap
 * pipeline, and optionally dispatches the real game main class.
 *
 * <pre>
 * java -cp ... org.trinityloader.core.TrinityLauncher \
 *     --trinity.gameDir ./run --trinity.mainClass net.minecraft.client.main.Main -- --username Dev
 * </pre>
 */
public class TrinityLauncher {
    public static final String ARG_GAME_DIR = "--trinity.gameDir";
    public static final String ARG_MAIN_CLASS = "--trinity.mainClass";
    public static final String ARG_VERSION = "--trinity.version";
    public static final String ARG_MC_VERSION = "--trinity.minecraftVersion";
    public static final String ARG_CLEAN_CACHE = "--trinity.cleanCache";
    public static final String ARG_DRY_RUN = "--trinity.dryRun";

    public static void main(String[] args) {
        printBanner();

        ParsedArguments parsed;
        try {
            parsed = parseArguments(args);
        } catch (IllegalArgumentException e) {
            System.err.println("[Trinity] " + e.getMessage());
            System.exit(1);
            return;
        }

        try {
            int exitCode = run(
                parsed.gameDir(),
                parsed.envType(),
                parsed.mainClass(),
                parsed.gameArgs(),
                parsed.trinityVersion(),
                parsed.minecraftVersion(),
                parsed.cleanCache());
            if (exitCode != 0) {
                System.exit(exitCode);
            }
        } catch (Exception e) {
            reportFailure(e);
            System.exit(1);
        }
    }

    /**
     * Backwards-compatible bootstrap-only entrypoint used by tooling and tests.
     */
    public static void launch(Path gameDir, EnvType envType) {
        try (BootstrapResult result = new TrinityBootstrap(gameDir, envType).bootstrap()) {
            printSummary(result);
        } catch (Exception e) {
            System.err.println("[Trinity] Bootstrap failed: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Runs the full pipeline and dispatches the game main class when supplied.
     *
     * @return the exit code reported by the game main method (0 on dry runs)
     */
    public static int run(
        Path gameDir,
        EnvType envType,
        String mainClass,
        List<String> gameArgs,
        String trinityVersion,
        String minecraftVersion,
        boolean cleanCache
    ) throws Exception {
        Path normalizedGameDir = gameDir.toAbsolutePath().normalize();

        if (cleanCache) {
            Path cacheDir = normalizedGameDir.resolve(".trinity").resolve("cache");
            new RemapCacheManager(cacheDir, trinityVersion).cleanCache();
            System.out.println("[Trinity] Cache cleared: " + cacheDir);
        }

        TrinityBootstrap bootstrap =
            new TrinityBootstrap(normalizedGameDir, envType, trinityVersion, minecraftVersion);

        try (BootstrapResult result = bootstrap.bootstrap()) {
            printSummary(result);

            if (mainClass == null || mainClass.isBlank()) {
                System.out.println("[Trinity] No game main class supplied; bootstrap dry run complete.");
                System.out.println("[Trinity] Use " + ARG_MAIN_CLASS + " <class> -- <game args> to launch.");
                return 0;
            }

            LifecycleContext context = result.context();
            result.lifecycle().fire(TrinityPhase.P4_LOAD_COMPLETE, context);
            result.lifecycle().fire(TrinityPhase.P5_GAME_READY, context);

            System.out.println("[Trinity] Dispatching game main class: " + mainClass);
            return new GameMainDispatcher(result.classLoader())
                .dispatch(new GameLaunchRequest(mainClass, gameArgs, envType, normalizedGameDir));
        }
    }

    private static ParsedArguments parseArguments(String[] args) {
        Path gameDir = Path.of(".");
        EnvType envType = EnvType.CLIENT;
        String mainClass = null;
        String trinityVersion = TrinityBootstrap.DEFAULT_TRINITY_VERSION;
        String minecraftVersion = TrinityBootstrap.DEFAULT_MINECRAFT_VERSION;
        boolean cleanCache = false;
        boolean dryRun = false;
        List<String> gameArgs = new ArrayList<>();
        boolean passthrough = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (passthrough) {
                gameArgs.add(arg);
                continue;
            }
            switch (arg) {
                case "--" -> passthrough = true;
                case ARG_GAME_DIR -> gameDir = Path.of(requireValue(args, ++i, arg));
                case ARG_MAIN_CLASS -> mainClass = requireValue(args, ++i, arg);
                case ARG_VERSION -> trinityVersion = requireValue(args, ++i, arg);
                case ARG_MC_VERSION -> minecraftVersion = requireValue(args, ++i, arg);
                case "--client" -> envType = EnvType.CLIENT;
                case "--server" -> envType = EnvType.SERVER;
                case ARG_CLEAN_CACHE -> cleanCache = true;
                case ARG_DRY_RUN -> dryRun = true;
                default -> gameArgs.add(arg);
            }
        }

        if (dryRun) {
            mainClass = null;
        }
        return new ParsedArguments(
            gameDir, envType, mainClass, List.copyOf(gameArgs), trinityVersion, minecraftVersion, cleanCache);
    }

    private static String requireValue(String[] args, int index, String argument) {
        if (index >= args.length || args[index] == null || args[index].isBlank()) {
            throw new IllegalArgumentException("Missing value for " + argument);
        }
        return args[index];
    }

    private static void printBanner() {
        System.out.println("==================================================");
        System.out.println("  Trinity Unified Mod Loader 1.0.0 (MC 1.21.1)    ");
        System.out.println("  Integrating Fabric, NeoForge and Forge into One ");
        System.out.println("==================================================");
    }

    private static void printSummary(BootstrapResult result) {
        System.out.println("[Trinity] Discovered " + result.mods().size() + " active mods.");
        for (ModMetadata mod : result.mods()) {
            System.out.println("  - [" + mod.type() + "] " + mod.id() + " " + mod.version());
        }
        System.out.println("[Trinity] Classpath entries: " + result.classpathJars().size());
    }

    private static void reportFailure(Exception failure) {
        DiagnosticResult diagnostic = new CrashReportAnalyzer().analyze(failure);
        System.err.println("================== [TRINITY CRASH DOCTOR] ==================");
        if (diagnostic.isIdentified()) {
            System.err.println("Target class: " + diagnostic.targetClass());
            System.err.println("Responsible mod: " + diagnostic.responsibleModHint());
            System.err.println("Root cause: " + diagnostic.rootCause());
            System.err.println("Suggested fix: " + diagnostic.suggestedFix());
        } else {
            System.err.println("Root cause: " + diagnostic.rootCause());
            System.err.println("Suggested fix: " + diagnostic.suggestedFix());
        }
        System.err.println("============================================================");
        failure.printStackTrace();
    }

    private record ParsedArguments(
        Path gameDir,
        EnvType envType,
        String mainClass,
        List<String> gameArgs,
        String trinityVersion,
        String minecraftVersion,
        boolean cleanCache
    ) {}
}
