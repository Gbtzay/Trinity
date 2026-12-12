package org.trinityloader.installer;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Installer entrypoint.
 *
 * <ul>
 *   <li>No arguments on a desktop environment: opens the graphical installer.</li>
 *   <li>{@code --gui}: forces the graphical installer (falls back to CLI when headless).</li>
 *   <li>Any other arguments: runs the CLI installer.</li>
 * </ul>
 */
public class InstallerMain {
    public static void main(String[] args) throws Exception {
        List<String> arguments = new ArrayList<>(List.of(args));
        boolean guiRequested = arguments.remove("--gui");
        boolean cliRequested = arguments.remove("--cli");

        boolean shouldOpenGui = guiRequested || (arguments.isEmpty() && !cliRequested);

        if (shouldOpenGui) {
            if (GraphicsEnvironment.isHeadless()) {
                System.out.println("[Trinity] Headless environment detected; falling back to CLI installer.");
            } else {
                InstallerWindow.showWindow();
                return;
            }
        }

        runCli(arguments);
    }

    private static void runCli(List<String> mutableArgs) throws Exception {
        List<String> args = new ArrayList<>(mutableArgs);
        // Flags: --production <neoforgeProfileId> --runtime-mod <jar> --early-locator <jar>
        String baseProfile = flagValue(args, "--production");
        String runtimeMod = flagValue(args, "--runtime-mod");
        String earlyLocator = flagValue(args, "--early-locator");
        String runtimeSha256 = flagValue(args, "--runtime-sha256");
        String earlyLocatorSha256 = flagValue(args, "--early-locator-sha256");
        args = args.stream()
            .filter(a -> !a.startsWith("--"))
            .toList();

        Path dotMinecraft = !args.isEmpty() && !args.get(0).isBlank()
            ? Path.of(args.get(0))
            : MinecraftPathDetector.detectDefault();

        String trinityVersion = args.size() > 1 && !args.get(1).isBlank() ? args.get(1) : "1.0.0";
        String mcVersion = args.size() > 2 && !args.get(2).isBlank() ? args.get(2) : "1.21.1";

        System.out.println("==================================================");
        System.out.println("  Trinity Loader Installer v" + trinityVersion);
        System.out.println("  Target Minecraft Version: " + mcVersion);
        System.out.println("  Target .minecraft: " + dotMinecraft.toAbsolutePath());
        System.out.println("==================================================");

        InstallerService service = new InstallerService();
        InstallerService.InstallResult result;
        if (baseProfile != null) {
            Path runtimeModJar = runtimeMod != null
                ? Path.of(runtimeMod)
                : null;
            Path earlyLocatorJar = earlyLocator != null
                ? Path.of(earlyLocator)
                : null;
            if (runtimeModJar == null || earlyLocatorJar == null) {
                throw new IllegalArgumentException(
                    "--production also requires --runtime-mod <jar> and --early-locator <jar>");
            }
            result = service.installProduction(dotMinecraft, trinityVersion, mcVersion,
                new InstallerService.NeoForgeInstall(baseProfile, baseProfile),
                runtimeModJar, earlyLocatorJar, runtimeSha256, earlyLocatorSha256);
            System.out.println("[Trinity] Base profile: " + baseProfile);
            System.out.println("[Trinity] Runtime mod SHA-256: " + result.runtimeModSha256());
            System.out.println("[Trinity] Early locator SHA-256: " + result.earlyLocatorSha256());
            if (result.rollbackHint() != null) {
                System.out.println("[Trinity] Upgrade backup created: " + result.rollbackHint());
            }
        } else {
            result = service.install(dotMinecraft, trinityVersion, mcVersion);
        }

        System.out.println("[Trinity] Deployed library: " + result.libraryJar().toAbsolutePath());
        System.out.println("[Trinity] Created launcher profile: " + result.profileJson().toAbsolutePath());
        System.out.println("--------------------------------------------------");
        System.out.println("Installation complete! You can now launch this version");
        System.out.println("in PCL2, HMCL, Prism Launcher, or the Official Launcher");
        System.out.println("as version: Trinity-" + mcVersion);
        System.out.println("==================================================");
    }

    /** Extracts {@code --flag value} pairs (consuming both tokens). */
    private static String flagValue(List<String> args, String flag) {
        for (int i = 0; i < args.size() - 1; i++) {
            if (flag.equals(args.get(i))) {
                String value = args.get(i + 1);
                args.remove(i);
                args.remove(i);
                return value;
            }
        }
        return null;
    }
}
