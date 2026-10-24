plugins {
    `java-library`
    id("net.neoforged.moddev") version "2.0.148"
}

// MDG is applied solely for the Minecraft compile classpath: the content
// entrypoint references Mojang-mapped classes. The jar itself stays a plain
// Fabric mod (fabric.mod.json, no mods.toml) - FML skips it, Trinity loads it.
neoForge {
    version = "21.1.264"
}

dependencies {
    implementation(project(":trinity-bridges:fabric-bridge"))
    compileOnly("org.slf4j:slf4j-api:2.0.9")
    // Only used by the build-time MixinFixtureGenerator (never by mod classes).
    implementation("org.ow2.asm:asm:9.7.1")
    // Real FabricLoader API: at runtime Trinity's shim classes replace it on
    // the classpath (the fat runtime jar strips the real loader).
    compileOnly("net.fabricmc:fabric-loader:0.16.5")
}

// Generates the intermediary-named mixin class that stands in for a real
// Loom-compiled Fabric mod; the jar task packages it together with the
// entrypoint and the mixins descriptor.
val generateMixinClasses = tasks.register<JavaExec>("generateMixinClasses") {
    group = "trinity"
    description = "Generates the intermediary mixin fixture class."
    val outDir = layout.buildDirectory.dir("generated/mixin-classes")
    outputs.dir(outDir)
    // Regenerate whenever the generator source or its compile output changes;
    // JavaExec's classpath input alone proved insufficient to trigger reruns.
    inputs.files(sourceSets.main.get().java)
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("org.trinityloader.testmod.fixture.MixinFixtureGenerator")
    doFirst {
        args(outDir.get().asFile.absolutePath)
    }
}

// Package the generated intermediary mixin class into the fixture jar.
tasks.jar {
    from(generateMixinClasses)
}
