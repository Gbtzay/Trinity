package org.trinityloader.doctor;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TrinityLogSummaryReportTest {

    @Test
    void summarizesMixedModsDegradationsAndOptionalSkips() {
        String log = """
            [15:15:35] [main/INFO] [TrinityEarly/]: [TrinityEarly] Queued 'appleskin.mixins.json' from mod appleskin
            [15:15:35] [main/INFO] [TrinityEarly/]: [TrinityEarly] Queued 'jade.mixins.json' from mod jade
            [15:15:35] [main/INFO] [ModDiscoverer/]:
                 Mod List:
            \t\tName Version (Mod Id)

            \t\tMinecraft 1.21.1 (minecraft)
            \t\tNeoForge 21.1.264 (neoforge)
            \t\tTrinity Unified Mod Loader 1.0.0 (trinity)
            [15:16:18] [modloading-sync-worker/INFO] [TrinityForge/]: [TrinityForge] Initialized Forge mod 'chunky' via org.popcraft.chunky.ChunkyForge
            [15:16:18] [modloading-sync-worker/INFO] [TrinityForge/]: [TrinityForge] Skipped client-only Forge mod 'mousetweaks' on dedicated server (InvocationTargetException)
            [15:16:18] [modloading-worker-0/INFO] [Trinity/]: [Trinity] Fabric shim degradations: 0
            [15:16:18] [modloading-worker-0/INFO] [Trinity/]: [Trinity] Optional integrations skipped (mod absent): 1
            [15:16:18] [modloading-worker-0/INFO] [Trinity/]: [Trinity] optional-skipped: mixin-target squeek/appleskin/mixin/JEIRenderHelperMixin -> mezz/jei/fabric/platform/RenderHelper (appleskin.jei.mixins.json of appleskin)
            """;

        TrinityLogSummaryReport report = TrinityLogSummaryReport.fromLog(log);

        assertThat(report.neoforgeMods()).containsExactly("neoforge", "trinity");
        assertThat(report.fabricMods()).containsExactly("appleskin", "jade");
        assertThat(report.forgeMods()).containsExactly("chunky", "mousetweaks");
        assertThat(report.skippedClientOnlyForgeMods()).containsExactly("mousetweaks");
        assertThat(report.reportedCoreDegradations()).isZero();
        assertThat(report.reportedOptionalSkips()).isEqualTo(1);
        assertThat(report.formatSummary())
            .contains("NeoForge mods (2): neoforge, trinity")
            .contains("Fabric mods (2): appleskin, jade")
            .contains("Forge mods (2): chunky, mousetweaks")
            .contains("Core degradations: 0")
            .contains("Optional integrations skipped: 1");
    }
}
