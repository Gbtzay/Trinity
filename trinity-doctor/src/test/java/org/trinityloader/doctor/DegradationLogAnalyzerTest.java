package org.trinityloader.doctor;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class DegradationLogAnalyzerTest {

    private final DegradationLogAnalyzer analyzer = new DegradationLogAnalyzer();

    @Test
    void testFinalIngredientBoundary() {
        DiagnosticResult result = analyzer.analyzeLine(
            "entrypoint net.fabricmc.fabric.impl.recipe.ingredient.CustomIngredientInit.onInitialize "
                + ":: java.lang.IncompatibleClassChangeError: class net.fabricmc.fabric.impl.recipe.ingredient.CustomIngredientImpl "
                + "cannot inherit from final class net.minecraft.world.item.crafting.Ingredient");
        assertThat(result.isIdentified()).isTrue();
        assertThat(result.rootCause()).contains("final");
        assertThat(result.suggestedFix()).contains("边界");
    }

    @Test
    void testMixinTimingBoundary() {
        DiagnosticResult result = analyzer.analyzeLine(
            "entrypoint net.fabricmc.fabric.impl.attachment.sync.AttachmentSync.onInitialize "
                + ":: java.lang.UnsupportedOperationException: Implemented via mixin");
        assertThat(result.isIdentified()).isTrue();
        assertThat(result.suggestedFix()).contains("ITransformationService");
    }

    @Test
    void testMenuRegistryBoundary() {
        DiagnosticResult result = analyzer.analyzeLine(
            "entrypoint net.fabricmc.fabric.impl.screenhandler.Networking.onInitialize "
                + ":: java.lang.IllegalArgumentException: Unsupported registry: minecraft:menu");
        assertThat(result.isIdentified()).isTrue();
        assertThat(result.rootCause()).contains("menu");
    }

    @Test
    void testPayloadChannelExtraction() {
        DiagnosticResult result = analyzer.analyzeLine(
            "entrypoint some.mod.SomeImpl.onInitialize :: java.lang.IllegalArgumentException: "
                + "Cannot register handler as no payload type has been registered "
                + "with name \"fabric:registry/sync/complete\" for SERVERBOUND CONFIGURATION");
        assertThat(result.isIdentified()).isTrue();
        assertThat(result.targetClass()).isEqualTo("fabric:registry/sync/complete");
    }

    @Test
    void testServerTomljScanBoundary() {
        DiagnosticResult result = analyzer.analyzeLine(
            "mod-scan trinity-runtime-1.0.0-SNAPSHOT-all.jar :: java.lang.ClassNotFoundException: org.tomlj.Toml");
        assertThat(result.isIdentified()).isTrue();
        assertThat(result.rootCause()).contains("tomlj");
    }

    @Test
    void testTagKeyMixinBoundary() {
        DiagnosticResult result = analyzer.analyzeLine(
            "listener SomeLambda failed: java.lang.NoSuchMethodError: "
                + "'java.lang.String net.minecraft.tags.TagKey.getTranslationKey()'");
        assertThat(result.isIdentified()).isTrue();
        assertThat(result.rootCause()).contains("TagKey");
    }

    @Test
    void testUnknownLineFallsThroughAsWorkItem() {
        DiagnosticResult result = analyzer.analyzeLine(
            "entrypoint some.mod.Other.onInitialize :: java.lang.NoSuchMethodError: whatever");
        assertThat(result.isIdentified()).isFalse();
        assertThat(result.suggestedFix()).contains("some.mod.Other");
    }

    @Test
    void testBatchAnalysisKeepsOrder() {
        List<DiagnosticResult> results = analyzer.analyze(List.of(
            "a :: cannot inherit from final class net.minecraft.world.item.crafting.Ingredient",
            "b :: Implemented via mixin"));
        assertThat(results).hasSize(2);
        assertThat(results.get(0).isIdentified()).isTrue();
        assertThat(results.get(1).isIdentified()).isTrue();
    }
}
