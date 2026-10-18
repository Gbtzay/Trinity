package org.trinityloader.installer;

import java.nio.file.Path;

public class InstallerMain {
    public static void main(String[] args) throws Exception {
        Path dotMinecraft = args.length > 0 && !args[0].isBlank()
                ? Path.of(args[0])
                : MinecraftPathDetector.detectDefault();

        String trinityVersion = args.length > 1 && !args[1].isBlank() ? args[1] : "1.0.0";
        String mcVersion = args.length > 2 && !args[2].isBlank() ? args[2] : "1.21.1";

        System.out.println("==================================================");
        System.out.println("  Trinity Loader Installer v" + trinityVersion);
        System.out.println("  Target Minecraft Version: " + mcVersion);
        System.out.println("  Target .minecraft: " + dotMinecraft.toAbsolutePath());
        System.out.println("==================================================");

        // 1. Deploy Trinity Core Library
        Path deployedLib = LibraryDeployer.deployLibrary(dotMinecraft, trinityVersion);
        System.out.println("[Trinity] Deployed library: " + deployedLib.toAbsolutePath());

        // 2. Generate standard profile version JSON
        ProfileGenerator generator = new ProfileGenerator();
        Path generatedProfile = generator.generateProfile(dotMinecraft, trinityVersion, mcVersion);
        System.out.println("[Trinity] Created launcher profile: " + generatedProfile.toAbsolutePath());

        System.out.println("--------------------------------------------------");
        System.out.println("Installation complete! You can now launch this version");
        System.out.println("in PCL2, HMCL, Prism Launcher, or the Official Launcher");
        System.out.println("as version: Trinity-" + mcVersion);
        System.out.println("==================================================");
    }
}
