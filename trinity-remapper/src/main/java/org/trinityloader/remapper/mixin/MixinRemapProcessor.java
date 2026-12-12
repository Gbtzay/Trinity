package org.trinityloader.remapper.mixin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Post-processes the mixin classes and refmap resources selected by the mod's configs. */
public final class MixinRemapProcessor {
    public Path apply(Path inputJar, Path outputJar, TinyMappingIndex index) throws IOException {
        Objects.requireNonNull(inputJar, "inputJar must not be null");
        Objects.requireNonNull(outputJar, "outputJar must not be null");
        Objects.requireNonNull(index, "index must not be null");
        if (!Files.isRegularFile(inputJar)) {
            throw new IllegalArgumentException("Input jar does not exist: " + inputJar);
        }

        Files.createDirectories(outputJar.toAbsolutePath().getParent());
        try (ZipFile zip = new ZipFile(inputJar.toFile())) {
            Map<String, MixinRefmap> refmaps = new HashMap<>();
            Map<String, Map<String, String>> selectors = new HashMap<>();
            for (MixinConfig config : MixinConfig.read(zip)) {
                String path = config.refmap();
                if (path != null && !refmaps.containsKey(path)) {
                    refmaps.put(path, MixinRefmap.read(zip, path, index));
                }
                MixinRefmap refmap = refmaps.get(path);
                for (String mixin : config.classes()) {
                    Map<String, String> references = refmap == null ? Map.of() : refmap.selectors().getOrDefault(mixin, Map.of());
                    // The same class can occur in two configs with different refmaps. Let
                    // Mixin resolve those keys against the active config at apply time.
                    selectors.merge(mixin, references, (a, b) -> a.equals(b) ? a : Map.of());
                }
            }
            MixinClassRemapper classRemapper = new MixinClassRemapper(index);
            classRemapper.setTargetRemaps(selectors);

            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outputJar))) {
                Set<String> written = new HashSet<>();
                var entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String name = entry.getName();
                    if (entry.isDirectory() || !written.add(name)) {
                        continue;
                    }
                    ZipEntry output = new ZipEntry(name);
                    if (entry.getTime() != -1) {
                        output.setTime(entry.getTime());
                    }
                    out.putNextEntry(output);
                    try (var in = zip.getInputStream(entry)) {
                        if (name.endsWith(".class") && selectors.containsKey(name.substring(0, name.length() - 6))) {
                            out.write(classRemapper.remap(in.readAllBytes()));
                        } else if (refmaps.containsKey(name) && refmaps.get(name).replacement() != null) {
                            out.write(refmaps.get(name).replacement());
                        } else {
                            in.transferTo(out);
                        }
                    }
                    out.closeEntry();
                }
            }
        }
        return outputJar;
    }
}
