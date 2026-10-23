plugins {
    `java-library`
}

dependencies {
    implementation(project(":trinity-bridges:fabric-bridge"))
    compileOnly("org.slf4j:slf4j-api:2.0.16")
    // Only used by the build-time MixinFixtureGenerator (never by mod classes).
    implementation("org.ow2.asm:asm:9.7.1")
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
