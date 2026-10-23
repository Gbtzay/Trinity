plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "trinity"

include(
    "trinity-common",
    "trinity-discovery",
    "trinity-remapper",
    "trinity-kernel",
    "trinity-mixin",
    "trinity-bridges:fabric-bridge",
    "trinity-bridges:forge-shim",
    "trinity-doctor",
    "trinity-installer",
    "trinity-runtime-neoforge",
    "trinity-testmod-fabric",
    "trinity-testmod-neoforge"
)
