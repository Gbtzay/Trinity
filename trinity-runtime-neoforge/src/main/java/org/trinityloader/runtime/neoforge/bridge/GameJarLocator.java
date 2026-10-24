package org.trinityloader.runtime.neoforge.bridge;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Locates the jar(s) providing the Minecraft classes at runtime, for use as
 * the remapper's classpath (member mappings only apply to classes TinyRemapper
 * can resolve; see TrinityRemapEngine.withClasspathJars).
 *
 * <p>In dev runs the game classes come from a ModLauncher {@code union:/}
 * URL over a plain file; in installed runs they come from the version's
 * libraries. Both shapes are reduced to plain file paths here.</p>
 */
public final class GameJarLocator {

    private GameJarLocator() {}

    /** Probe classes covering server, client and shared distributions. */
    private static final String[] PROBE_CLASSES = {
        "net.minecraft.server.Main",
        "net.minecraft.client.main.Main",
        "net.minecraft.world.item.ItemStack",
    };

    /**
     * Intermediary-namespaced game jars (built from the official jars with the
     * native official->intermediary mapping). Member mappings only resolve
     * when the classpath hierarchy matches the input namespace, so these are
     * strongly preferred over the located Mojmap jar.
     *
     * <p>Set via {@code -Dtrinity.intermediaryGameJars=<path>[;<path>]}.</p>
     */
    public static List<Path> locate() {
        String explicit = System.getProperty("trinity.intermediaryGameJars");
        if (explicit != null && !explicit.isBlank()) {
            List<Path> jars = new ArrayList<>();
            // Split on ';' only: splitting on ':' too would cut Windows paths
            // at the drive letter ("D:\..." -> "D" + "\..." which then parses
            // as a UNC path and never resolves to a file).
            for (String part : explicit.split(";")) {
                if (part.isBlank()) {
                    continue;
                }
                Path candidate = Path.of(part.trim().replace("\\\\", "\\"));
                if (Files.isRegularFile(candidate) && !jars.contains(candidate)) {
                    jars.add(candidate);
                }
            }
            if (!jars.isEmpty()) {
                return jars;
            }
        }

        List<Path> jars = new ArrayList<>();
        for (String probe : PROBE_CLASSES) {
            try {
                Class<?> clazz = Class.forName(probe, false,
                    GameJarLocator.class.getClassLoader());
                var codeSource = clazz.getProtectionDomain().getCodeSource();
                if (codeSource == null) {
                    continue;
                }
                URL source = codeSource.getLocation();
                if (source == null) {
                    continue;
                }
                Path file = toPlainFile(source);
                if (file != null && Files.isRegularFile(file) && !jars.contains(file)) {
                    jars.add(file);
                }
            } catch (Throwable ignored) {
                // Probe class absent in this distribution.
            }
        }
        return jars;
    }

    /**
     * Locates the runtime game jar(s) in the names the running game actually
     * uses (modern NeoForge: Mojmap-style names). Used for pre-flight mixin
     * audits, which check targets of ALREADY-remapped mixin classes.
     */
    public static List<Path> locateRuntimeGameJars() {
        List<Path> jars = new ArrayList<>();
        for (String probe : PROBE_CLASSES) {
            try {
                Class<?> clazz = Class.forName(probe, false,
                    GameJarLocator.class.getClassLoader());
                var codeSource = clazz.getProtectionDomain().getCodeSource();
                if (codeSource == null) {
                    continue;
                }
                URL source = codeSource.getLocation();
                if (source == null) {
                    continue;
                }
                Path file = toPlainFile(source);
                if (file != null && Files.isRegularFile(file) && !jars.contains(file)) {
                    jars.add(file);
                }
            } catch (Throwable ignored) {
                // Probe class absent in this distribution.
            }
        }
        return jars;
    }

    /** Reduces file:/ and ModLauncher union:/ URLs to a plain file path. */
    private static Path toPlainFile(URL url) {
        try {
            String protocol = url.getProtocol();
            if ("file".equals(protocol)) {
                return Path.of(url.toURI());
            }
            if ("union".equals(protocol)) {
                // union:/<real-path>%23<memberIndex>!/ or union:/<real-path>!/
                // The %23NNN suffix is ModLauncher's union member numbering,
                // NOT an encoded '#' in the file name - strip it.
                String text = url.toString();
                int scheme = text.indexOf(":/");
                String rest = text.substring(scheme + 2);
                int bang = rest.indexOf("!/");
                if (bang >= 0) {
                    rest = rest.substring(0, bang);
                }
                java.util.regex.Matcher memberIndex =
                    java.util.regex.Pattern.compile("%23\\d+$").matcher(rest);
                if (memberIndex.find()) {
                    rest = rest.substring(0, memberIndex.start());
                }
                Path candidate = Path.of(rest);
                if (Files.isRegularFile(candidate)) {
                    return candidate;
                }
                // Fallback for a genuinely encoded '#' in the path.
                Path decoded = Path.of(rest.replace("%23", "#"));
                return Files.isRegularFile(decoded) ? decoded : null;
            }
        } catch (Exception ignored) {
            // Unsupported shape; caller skips this source.
        }
        return null;
    }
}
