package org.trinityloader.remapper.accesswidener;

import org.trinityloader.remapper.mixin.TinyMappingIndex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Converts Fabric {@link AccessWidener} entries into NeoForge
 * {@code META-INF/accesstransformer.cfg} rules, remapping Intermediary targets
 * to Mojmap when the widener uses the {@code intermediary} namespace.
 */
public final class AccessWidenerToAccessTransformer {

    /**
     * Fields rewritten by NeoForge's {@code ReplaceFieldWithGetterAccess} coremod,
     * which asserts that each field remains {@code private}.
     */
    private static final Set<String> NEOFORGE_PRIVATE_COREMOD_FIELDS = Set.of(
        "net.minecraft.world.level.biome.Biome climateSettings",
        "net.minecraft.world.level.biome.Biome specialEffects",
        "net.minecraft.world.level.levelgen.structure.Structure settings",
        "net.minecraft.world.level.block.FlowerPotBlock potted"
    );

    private AccessWidenerToAccessTransformer() {}

    public static List<String> convert(AccessWidener widener, TinyMappingIndex mappings) {
        Objects.requireNonNull(widener, "widener must not be null");
        return convertAll(List.of(widener), mappings);
    }

    public static List<String> convertAll(Collection<AccessWidener> wideners, TinyMappingIndex mappings) {
        Objects.requireNonNull(wideners, "wideners must not be null");
        TinyMappingIndex index = mappings != null ? mappings : TinyMappingIndex.empty();

        // targetKey ("a.b.C", "a.b.C field", "a.b.C method(I)V") -> whether -f (unfinal) is required
        Map<String, Boolean> targets = new LinkedHashMap<>();
        for (AccessWidener widener : wideners) {
            if (widener == null || widener.isEmpty()) {
                continue;
            }
            boolean remap = "intermediary".equalsIgnoreCase(widener.namespace());
            for (AccessWidenerEntry entry : widener.entries()) {
                String target = formatTarget(entry, remap, index);
                if (entry.targetType() == AccessWidenerEntry.TargetType.FIELD
                    && NEOFORGE_PRIVATE_COREMOD_FIELDS.contains(target)) {
                    continue;
                }
                boolean removeFinal = entry.operation().isExtendable() || entry.operation().isMutable();
                targets.merge(target, removeFinal, (a, b) -> a || b);
            }
        }

        List<String> lines = new ArrayList<>(targets.size());
        for (Map.Entry<String, Boolean> entry : targets.entrySet()) {
            String modifier = entry.getValue() ? "public-f" : "public";
            lines.add(modifier + " " + entry.getKey());
        }
        return List.copyOf(lines);
    }

    private static String formatTarget(AccessWidenerEntry entry, boolean remap, TinyMappingIndex index) {
        String ownerInternal = entry.owner();
        String mappedOwnerInternal = remap
            ? Objects.requireNonNullElse(index.remapClass(ownerInternal), ownerInternal)
            : ownerInternal;
        String ownerDotted = mappedOwnerInternal.replace('/', '.');

        return switch (entry.targetType()) {
            case CLASS -> ownerDotted;
            case FIELD -> {
                String fieldName = remap
                    ? index.remapQualifiedFieldName(ownerInternal, entry.name(), entry.descriptor())
                    : entry.name();
                yield ownerDotted + " " + fieldName;
            }
            case METHOD -> {
                String methodName = remap
                    ? index.remapQualifiedMethodName(ownerInternal, entry.name(), entry.descriptor())
                    : entry.name();
                String methodDesc = remap
                    ? index.remapDescriptor(entry.descriptor())
                    : entry.descriptor();
                yield ownerDotted + " " + methodName + methodDesc;
            }
        };
    }
}
