package org.trinityloader.doctor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * CLI entrypoint for analyzing a Trinity runtime log and printing a mod
 * inventory and degradation summary.
 */
public final class DoctorMain {
    private DoctorMain() {}

    private static final Pattern COMPONENT = Pattern.compile(
        "trinity-(runtime|early-locator)-([0-9][a-zA-Z0-9.+_-]*)-all\\.jar");

    static String readLog(Path file) throws IOException {
        // Native Windows libraries may emit local-codepage device names in a UTF-8 log.
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    static String componentAdvice(String log, Path mods) throws IOException {
        Set<String> runtime = new LinkedHashSet<>();
        Set<String> locator = new LinkedHashSet<>();
        boolean inventory = mods != null && Files.isDirectory(mods);
        String evidence = log;
        if (inventory) {
            try (var files = Files.list(mods)) {
                evidence = String.join("\n", files.filter(Files::isRegularFile)
                    .map(p -> p.getFileName().toString())
                    .filter(name -> COMPONENT.matcher(name).matches()).toList());
            }
        }
        var matcher = COMPONENT.matcher(evidence);
        while (matcher.find()) {
            ("runtime".equals(matcher.group(1)) ? runtime : locator).add(matcher.group(2));
        }
        StringBuilder advice = new StringBuilder();
        if ((inventory && runtime.isEmpty()) || log.contains("[TrinityEarly] runtime mod file was not present")) {
            advice.append("Check trinity-runtime-<version>-all.jar in mods and restart NeoForge.\n");
        }
        // A working locator may never print its own filename in latest.log.
        if (inventory && locator.isEmpty()) {
            advice.append("Install trinity-early-locator-<version>-all.jar from the same release in mods.\n");
        }
        if (runtime.size() > 1 || locator.size() > 1
                || (!runtime.isEmpty() && !locator.isEmpty() && !runtime.equals(locator))) {
            advice.append("Mixed Trinity versions: runtime ").append(runtime).append(", locator ")
                .append(locator).append(". Keep one runtime and one early locator from the same release.\n");
        }
        return advice.toString();
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || args[0].isBlank()) {
            System.err.println("Usage: DoctorMain <path-to-latest.log> [mods-directory]");
            System.exit(1);
            return;
        }
        Path logFile = Path.of(args[0]);
        String content = readLog(logFile);
        TrinityLogSummaryReport report = TrinityLogSummaryReport.fromLog(content);
        System.out.print(report.formatSummary());
        Path mods = args.length > 1 ? Path.of(args[1]) : null;
        if (mods != null && !Files.isDirectory(mods)) {
            throw new IllegalArgumentException("Mods directory not found: " + mods);
        }
        System.out.print(componentAdvice(content, mods));
    }
}
