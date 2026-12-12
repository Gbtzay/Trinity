package org.trinityloader.doctor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * CLI entrypoint for analyzing a Trinity runtime log and printing a mod
 * inventory and degradation summary.
 */
public final class DoctorMain {
    private DoctorMain() {}

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || args[0].isBlank()) {
            System.err.println("Usage: DoctorMain <path-to-latest.log>");
            System.exit(1);
            return;
        }
        Path logFile = Path.of(args[0]);
        String content = Files.readString(logFile, StandardCharsets.UTF_8);
        TrinityLogSummaryReport report = TrinityLogSummaryReport.fromLog(content);
        System.out.print(report.formatSummary());
    }
}
