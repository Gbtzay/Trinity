package org.trinityloader.doctor;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class CrashReportAnalyzerShimTest {
    private final CrashReportAnalyzer analyzer = new CrashReportAnalyzer();

    @Test
    void testFabricApiShimGapAttribution() {
        var error = new RuntimeException(new NoClassDefFoundError(
            "net/fabricmc/fabric/api/item/group/v1/ItemGroupEvents"));
        var result = analyzer.analyze(error);

        assertThat(result.isIdentified()).isTrue();
        assertThat(result.targetClass()).contains("net.fabricmc.fabric.api");
        assertThat(result.rootCause()).contains("垫片覆盖缺口");
        assertThat(result.suggestedFix()).contains("实现");
    }

    @Test
    void testMethodrefCorruptionAttribution() {
        var error = new IllegalStateException(
            "Method 'net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry "
                + "net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.playS2C()' "
                + "must be Methodref constant");
        var result = analyzer.analyze(error);

        assertThat(result.isIdentified()).isTrue();
        assertThat(result.targetClass()).isEqualTo("remap:Methodref");
        assertThat(result.rootCause()).contains("垫片签名");
        assertThat(result.suggestedFix()).contains("核对垫片类的方法签名");
    }
}
