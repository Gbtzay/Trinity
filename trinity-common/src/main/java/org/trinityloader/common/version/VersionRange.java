package org.trinityloader.common.version;

public record VersionRange(String raw) {
    public static VersionRange parse(String raw) {
        return new VersionRange(raw == null ? "*" : raw.trim());
    }

    public boolean matches(String version) {
        if ("*".equals(raw) || "".equals(raw)) return true;
        if (version == null) return false;
        if (raw.startsWith(">=")) {
            String floor = raw.substring(2).trim();
            return compare(version, floor) >= 0;
        }
        return raw.equals(version);
    }

    private static int compare(String v1, String v2) {
        String[] parts1 = v1.split("[.\\-+]");
        String[] parts2 = v2.split("[.\\-+]");
        int length = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < length; i++) {
            int p1 = i < parts1.length ? tryParseInt(parts1[i]) : 0;
            int p2 = i < parts2.length ? tryParseInt(parts2[i]) : 0;
            if (p1 != p2) return Integer.compare(p1, p2);
        }
        return 0;
    }

    private static int tryParseInt(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
