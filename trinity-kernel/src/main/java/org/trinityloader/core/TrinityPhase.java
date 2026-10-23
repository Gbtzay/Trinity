package org.trinityloader.core;

/**
 * Unified lifecycle phases, aligned with the Trinity lockstep specification.
 * Fabric and NeoForge/Forge stages are mapped onto the same ordered timeline.
 */
public enum TrinityPhase {
    P0_BOOTSTRAP("Bootstrap & Discovery"),
    P1_CONSTRUCTION("Mod Construction"),
    P2_COMMON_INIT("Common Initialization"),
    P3_ENVIRONMENT_SETUP("Environment Setup"),
    P4_LOAD_COMPLETE("Load Complete"),
    P5_GAME_READY("Game Ready");

    private final String displayName;

    TrinityPhase(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }
}
