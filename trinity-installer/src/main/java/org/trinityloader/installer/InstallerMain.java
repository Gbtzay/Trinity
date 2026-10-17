package org.trinityloader.installer;

import java.nio.file.Path;

public class InstallerMain {
    public static void main(String[] args) throws Exception {
        Path dotMinecraft = Path.of(System.getProperty("user.home"), ".minecraft");
        if (args.length > 0) {
            dotMinecraft = Path.of(args[0]);
        }
        String trinityVersion = args.length > 1 ? args[1] : "1.0.0";
        String mcVersion = args.length > 2 ? args[2] : "1.21.1";

        ProfileGenerator generator = new ProfileGenerator();
        Path generated = generator.generateProfile(dotMinecraft, trinityVersion, mcVersion);
        System.out.println("Trinity profile installed successfully to: " + generated.toAbsolutePath());
    }
}
