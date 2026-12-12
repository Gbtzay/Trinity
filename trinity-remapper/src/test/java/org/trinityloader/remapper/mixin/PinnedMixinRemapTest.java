package org.trinityloader.remapper.mixin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PinnedMixinRemapTest {
    @TempDir Path tempDir;

    // Use the same two transforms as the runtime, with fresh outputs. The real-mod
    // download is optional for offline checkouts; the synthetic regressions always run.
    private ZipFile transform(String mod) throws Exception {
        Path fixture = Path.of("../trinity-runtime-neoforge/build/real-mods", mod + ".jar");
        assumeTrue(Files.isRegularFile(fixture), () -> "Pinned fixture unavailable: " + fixture);
        Path mapping = Path.of("build/generated/resources/mappings/1.21.1-intermediary-to-mojmap-full.tiny");
        Path intermediate = tempDir.resolve("remapped.jar");
        new TrinityRemapEngine(mapping).remap(fixture, intermediate);
        Path output = tempDir.resolve("mixins.jar");
        new MixinRemapProcessor().apply(intermediate, output, TinyMappingIndex.load(mapping));
        return new ZipFile(output.toFile());
    }

    @Test
    void ferriteCoreShadowAndCallSiteMatchTheBlockStateBaseTarget() throws Exception {
        String pkg = "malte0811/ferritecore/mixin/blockstatecache/";
        try (ZipFile zip = transform("ferrite-core")) {
            ClassNode node = mixin(zip, pkg + "BlockStateBaseMixin");
            assertThat(node.methods).anyMatch(m -> m.name.equals("asState")
                && m.desc.equals("()Lnet/minecraft/world/level/block/state/BlockState;"));
            assertThat(node.methods.stream().flatMap(m -> java.util.Arrays.stream(m.instructions.toArray()))
                .filter(i -> i instanceof MethodInsnNode call && call.owner.equals(node.name))
                .map(i -> ((MethodInsnNode) i).name)).contains("asState").doesNotContain("method_26233");
            String target = "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase$Cache";
            ClassNode cache = mixin(zip, pkg + "BlockStateCacheMixin");
            assertThat(cache.invisibleAnnotations.getFirst().values).contains("targets", List.of(target));
            assertRefmap(zip, "ferritecore-7.0.3-fabric-refmap.json", cache.name, target, target.replace('.', '/'));
        }
    }

    @Test
    void appleSkinBindsYarnMethodSelectorsAndNestedTooltipArgument() throws Exception {
        String pkg = "squeek/appleskin/mixin/";
        try (ZipFile zip = transform("appleskin")) {
            String login = "Lnet/minecraft/server/players/PlayerList;placeNewPlayer(Lnet/minecraft/network/Connection;"
                + "Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/server/network/CommonListenerCookie;)V";
            String tooltip = "Lnet/minecraft/world/item/ItemStack;getTooltipLines(Lnet/minecraft/world/item/Item$TooltipContext;"
                + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/TooltipFlag;)Ljava/util/List;";
            assertThat(injectionMethods(mixin(zip, pkg + "PlayerManagerMixin"))).containsExactly(login);
            assertThat(injectionMethods(mixin(zip, pkg + "ItemStackMixin"))).containsExactly(tooltip);
            assertRefmap(zip, "appleskin-fabric-refmap.json", pkg + "PlayerManagerMixin", "onPlayerConnect", login);
            assertRefmap(zip, "appleskin-fabric-refmap.json", pkg + "ItemStackMixin", "getTooltip", tooltip);
        }
    }

    @Test
    void clumpsRetainsBothOverloadKeysInItsDottedRefmap() throws Exception {
        String owner = "Lnet/minecraft/world/entity/ExperienceOrb;";
        try (ZipFile zip = transform("clumps")) {
            ClassNode node = mixin(zip, "com/blamejared/clumps/mixin/MixinExperienceOrb");
            for (String key : List.of("canMerge(" + owner + ")Z", "canMerge(" + owner + "II)Z")) {
                assertRefmap(zip, "clumps.refmap.json", node.name, key, owner + key);
                assertThat(injectionMethods(node)).contains(owner + key);
            }
        }
    }

    private static ClassNode mixin(ZipFile zip, String name) throws IOException {
        var node = new ClassNode();
        try (var in = zip.getInputStream(zip.getEntry(name + ".class"))) {
            new ClassReader(in).accept(node, 0);
        }
        return node;
    }

    private static List<String> injectionMethods(ClassNode node) {
        return node.methods.stream().filter(m -> m.visibleAnnotations != null)
            .flatMap(m -> m.visibleAnnotations.stream())
            .filter(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;"))
            .flatMap(a -> ((List<?>) element(a, "method")).stream()).map(String.class::cast).toList();
    }

    private static Object element(AnnotationNode annotation, String name) {
        return annotation.values.get(annotation.values.indexOf(name) + 1);
    }

    private static void assertRefmap(ZipFile zip, String resource, String mixin, String key, String value) throws IOException {
        try (var reader = new InputStreamReader(zip.getInputStream(zip.getEntry(resource)), StandardCharsets.UTF_8)) {
            JsonObject refmap = JsonParser.parseReader(reader).getAsJsonObject();
            for (var table : List.of(refmap.getAsJsonObject("mappings"), refmap.getAsJsonObject("data").getAsJsonObject("named:intermediary"))) {
                assertThat(table.getAsJsonObject(mixin).get(key).getAsString()).as("%s in %s", key, resource).isEqualTo(value);
            }
        }
    }
}
