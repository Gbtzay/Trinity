package org.trinityloader.runtime.neoforge.bridge;

import java.util.LinkedHashSet;
import java.util.Set;

final class EarlyMixinConfigState {

    private EarlyMixinConfigState() {}

    static Set<String> parse(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        Set<String> configs = new LinkedHashSet<>();
        for (String config : value.split(";")) {
            if (!config.isBlank()) {
                configs.add(config.trim());
            }
        }
        return Set.copyOf(configs);
    }
}
