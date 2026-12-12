package org.trinityloader.doctor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses a Trinity runtime log ({@code latest.log} or console output) into a
 * structured summary listing NeoForge, Fabric, and Forge mods alongside core
 * degradation diagnostics and optional-integration skips.
 */
public record TrinityLogSummaryReport(
    Set<String> neoforgeMods,
    Set<String> fabricMods,
    Set<String> forgeMods,
    Set<String> skippedClientOnlyForgeMods,
    int reportedCoreDegradations,
    List<DiagnosticResult> coreDegradationDiagnostics,
    int reportedOptionalSkips,
    List<String> optionalSkipDetails
) {
    private static final Pattern NEO_MOD_ENTRY =
        Pattern.compile("^\\s{2,}.+?\\s+\\(([a-z0-9_.-]+)\\)\\s*$");
    private static final Pattern FABRIC_MIXIN_MOD =
        Pattern.compile("(?:Queued|Registered mixin config|Skipped early-queued) '[^']+' from mod ([a-z0-9_.-]+)");
    private static final Pattern FORGE_INIT =
        Pattern.compile("\\[TrinityForge] Initialized Forge mod '([^']+)'");
    private static final Pattern FORGE_CLIENT_SKIP =
        Pattern.compile("\\[TrinityForge] Skipped client-only Forge mod '([^']+)'");
    private static final Pattern CORE_DEG_COUNT =
        Pattern.compile("\\[Trinity] Fabric shim degradations(?: total)?: (\\d+)");
    private static final Pattern CORE_DEG_LINE =
        Pattern.compile("\\[Trinity] degraded: (.+)$");
    private static final Pattern OPT_SKIP_COUNT =
        Pattern.compile("\\[Trinity] Optional integrations skipped \\(mod absent\\): (\\d+)");
    private static final Pattern OPT_SKIP_LINE =
        Pattern.compile("\\[Trinity] optional-skipped: (.+)$");

    public static TrinityLogSummaryReport fromLog(String logContent) {
        Set<String> neoMods = new LinkedHashSet<>();
        Set<String> fabricMods = new LinkedHashSet<>();
        Set<String> forgeMods = new LinkedHashSet<>();
        Set<String> skippedClientForge = new LinkedHashSet<>();
        List<String> rawDegradations = new ArrayList<>();
        List<String> optionalSkips = new ArrayList<>();
        int reportedCore = 0;
        int reportedOptional = 0;

        if (logContent != null && !logContent.isEmpty()) {
            boolean inModList = false;
            for (String line : logContent.split("\\R")) {
                if (line.contains("Mod List:")) {
                    inModList = true;
                    continue;
                }
                if (inModList) {
                    if (line.contains("Name Version (Mod Id)") || line.isBlank()) {
                        continue;
                    }
                    Matcher m = NEO_MOD_ENTRY.matcher(line);
                    if (m.matches()) {
                        String id = m.group(1);
                        if (!"minecraft".equals(id)) {
                            neoMods.add(id);
                        }
                        continue;
                    } else {
                        inModList = false;
                    }
                }

                Matcher fm = FABRIC_MIXIN_MOD.matcher(line);
                if (fm.find()) {
                    fabricMods.add(fm.group(1));
                }
                Matcher fi = FORGE_INIT.matcher(line);
                if (fi.find()) {
                    forgeMods.add(fi.group(1));
                }
                Matcher fs = FORGE_CLIENT_SKIP.matcher(line);
                if (fs.find()) {
                    forgeMods.add(fs.group(1));
                    skippedClientForge.add(fs.group(1));
                }
                Matcher cd = CORE_DEG_COUNT.matcher(line);
                if (cd.find()) {
                    reportedCore = Math.max(reportedCore, Integer.parseInt(cd.group(1)));
                }
                Matcher cdl = CORE_DEG_LINE.matcher(line);
                if (cdl.find()) {
                    rawDegradations.add(cdl.group(1).trim());
                }
                Matcher os = OPT_SKIP_COUNT.matcher(line);
                if (os.find()) {
                    reportedOptional = Math.max(reportedOptional, Integer.parseInt(os.group(1)));
                }
                Matcher osl = OPT_SKIP_LINE.matcher(line);
                if (osl.find()) {
                    optionalSkips.add(osl.group(1).trim());
                }
            }
        }

        DegradationLogAnalyzer analyzer = new DegradationLogAnalyzer();
        List<DiagnosticResult> diagnostics = analyzer.analyze(rawDegradations);
        int coreCount = Math.max(reportedCore, rawDegradations.size());
        int optCount = Math.max(reportedOptional, optionalSkips.size());
        return new TrinityLogSummaryReport(
            Collections.unmodifiableSet(neoMods),
            Collections.unmodifiableSet(fabricMods),
            Collections.unmodifiableSet(forgeMods),
            Collections.unmodifiableSet(skippedClientForge),
            coreCount,
            Collections.unmodifiableList(diagnostics),
            optCount,
            Collections.unmodifiableList(optionalSkips)
        );
    }

    public String formatSummary() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Trinity Doctor Log Summary ===\n");
        sb.append("NeoForge mods (").append(neoforgeMods.size()).append("): ")
            .append(neoforgeMods.isEmpty() ? "(none)" : String.join(", ", neoforgeMods)).append('\n');
        sb.append("Fabric mods (").append(fabricMods.size()).append("): ")
            .append(fabricMods.isEmpty() ? "(none)" : String.join(", ", fabricMods)).append('\n');
        sb.append("Forge mods (").append(forgeMods.size()).append("): ")
            .append(forgeMods.isEmpty() ? "(none)" : String.join(", ", forgeMods)).append('\n');
        if (!skippedClientOnlyForgeMods.isEmpty()) {
            sb.append("  Client-only Forge mods skipped on server: ")
                .append(String.join(", ", skippedClientOnlyForgeMods)).append('\n');
        }
        sb.append("Core degradations: ").append(reportedCoreDegradations).append('\n');
        for (DiagnosticResult diag : coreDegradationDiagnostics) {
            sb.append("  - [").append(diag.isIdentified() ? "KNOWN" : "UNKNOWN").append("] ")
                .append(diag.responsibleModHint()).append(" -> ").append(diag.rootCause()).append('\n');
            if (diag.suggestedFix() != null && !diag.suggestedFix().isBlank()) {
                sb.append("    Fix: ").append(diag.suggestedFix()).append('\n');
            }
        }
        if (reportedCoreDegradations > 0 && coreDegradationDiagnostics.isEmpty()) {
            sb.append("  Check the full latest.log for [Trinity] degraded: lines and verify mod dependencies.\n");
        }
        sb.append("Optional integrations skipped: ").append(reportedOptionalSkips).append('\n');
        for (String detail : optionalSkipDetails) {
            sb.append("  - ").append(detail).append('\n');
        }
        return sb.toString();
    }
}
