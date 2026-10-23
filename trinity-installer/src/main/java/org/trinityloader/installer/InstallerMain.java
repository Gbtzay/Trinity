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

    private static void runCli(List<String> args) throws Exception {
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

        InstallerService.InstallResult result =
            new InstallerService().install(dotMinecraft, trinityVersion, mcVersion);

        System.out.println("[Trinity] Deployed library: " + result.libraryJar().toAbsolutePath());
        System.out.println("[Trinity] Created launcher profile: " + result.profileJson().toAbsolutePath());
        System.out.println("--------------------------------------------------");
        System.out.println("Installation complete! You can now launch this version");
        System.out.println("in PCL2, HMCL, Prism Launcher, or the Official Launcher");
        System.out.println("as version: Trinity-" + mcVersion);
        System.out.println("==================================================");
    }
}
