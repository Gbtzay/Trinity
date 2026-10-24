package org.trinityloader.common.version;

/**
 * Fabric-style version range: a space-separated list of constraints, all of
 * which must match (e.g. {@code ">=1.21.1 <1.22"}). Supported constraint
 * forms: {@code *}, exact, {@code >=v <=v >v <v}, {@code ~v}, {@code ^v} and
 * {@code x}/{@code *} component wildcards like {@code 1.21.x}.
 */
public record VersionRange(String raw) {
    public static VersionRange parse(String raw) {
        return new VersionRange(raw == null ? "*" : raw.trim());
    }

    public boolean matches(String version) {
        if ("*".equals(raw) || raw.isEmpty()) {
            return true;
        }
        if (version == null) {
            return false;
        }
        for (String clause : raw.split("\\s+")) {
            if (!clauseMatches(clause.trim(), version.trim())) {
                return false;
            }
        }
        return true;
    }

    private boolean clauseMatches(String clause, String version) {
        if (clause.isEmpty() || "*".equals(clause)) {
            return true;
        }
        if (clause.startsWith(">=")) {
            return compare(version, clause.substring(2).trim()) >= 0;
        }
        if (clause.startsWith("<=")) {
            return compare(version, clause.substring(2).trim()) <= 0;
        }
        if (clause.startsWith(">")) {
            return compare(version, clause.substring(1).trim()) > 0;
        }
        if (clause.startsWith("<")) {
            return compare(version, clause.substring(1).trim()) < 0;
        }
        if (clause.startsWith("~")) {
            return samePrefix(version, clause.substring(1).trim(), 2);
        }
        if (clause.startsWith("^")) {
            return samePrefix(version, clause.substring(1).trim(), 1);
        }
        if (clause.endsWith(".x") || clause.endsWith(".*")) {
            return version.startsWith(clause.substring(0, clause.length() - 2));
        }
        return clause.equals(version);
    }

    /** @return true when the first {@code components} numeric parts agree. */
    private static boolean samePrefix(String version, String reference, int components) {
        String[] v = split(version);
        String[] r = split(reference);
        for (int i = 0; i < components; i++) {
            int a = i < v.length ? tryParseInt(v[i]) : 0;
            int b = i < r.length ? tryParseInt(r[i]) : 0;
            if (a != b) {
                return false;
            }
        }
        return true;
    }

    private static int compare(String v1, String v2) {
        String[] parts1 = split(v1);
        String[] parts2 = split(v2);
        int length = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < length; i++) {
            int p1 = i < parts1.length ? tryParseInt(parts1[i]) : 0;
            int p2 = i < parts2.length ? tryParseInt(parts2[i]) : 0;
            if (p1 != p2) {
                return Integer.compare(p1, p2);
            }
        }
        return 0;
    }

    private static String[] split(String version) {
        return version.split("[.\\-+_]");
    }

    private static int tryParseInt(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
