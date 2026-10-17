package org.trinityloader.doctor;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

public class CrashReportAnalyzerTest {
    @Test
    void testAnalyzeMixinConflict() {
        Throwable mixinException = new RuntimeException(
            "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: Critical injection failure: Overwrite in sample_fabric_mod.mixins.json:BlockMixin failed targeting net.minecraft.world.level.block.Block"
        );

        CrashReportAnalyzer analyzer = new CrashReportAnalyzer();
        DiagnosticResult result = analyzer.analyze(mixinException);

        assertThat(result.isIdentified()).isTrue();
        assertThat(result.targetClass()).isEqualTo("net.minecraft.world.level.block.Block");
        assertThat(result.responsibleModHint()).contains("sample_fabric_mod");
        assertThat(result.suggestedFix()).contains("NeoForge 原生版本");
    }

    @Test
    void testAnalyzeUnknownException() {
        Throwable unknownException = new NullPointerException("Null reference encountered");

        CrashReportAnalyzer analyzer = new CrashReportAnalyzer();
        DiagnosticResult result = analyzer.analyze(unknownException);

        assertThat(result.isIdentified()).isFalse();
        assertThat(result.targetClass()).isNull();
        assertThat(result.responsibleModHint()).isNull();
        assertThat(result.rootCause()).isEqualTo("未知底层异常");
        assertThat(result.suggestedFix()).contains("trinity.log");
    }

    @Test
    void testAnalyzeNullThrowable() {
        CrashReportAnalyzer analyzer = new CrashReportAnalyzer();
        DiagnosticResult result = analyzer.analyze(null);

        assertThat(result.isIdentified()).isFalse();
        assertThat(result.targetClass()).isNull();
        assertThat(result.responsibleModHint()).isNull();
    }

    @Test
    void testAnalyzeWrappedMixinConflict() {
        Throwable mixinException = new RuntimeException(
            "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: Critical injection failure: Overwrite in sample_fabric_mod.mixins.json:BlockMixin failed targeting net.minecraft.world.level.block.Block"
        );
        Throwable wrapperException = new IllegalStateException("Failed to bootstrap mod container", mixinException);

        CrashReportAnalyzer analyzer = new CrashReportAnalyzer();
        DiagnosticResult result = analyzer.analyze(wrapperException);

        assertThat(result.isIdentified()).isTrue();
        assertThat(result.targetClass()).isEqualTo("net.minecraft.world.level.block.Block");
        assertThat(result.responsibleModHint()).contains("sample_fabric_mod");
    }
}
