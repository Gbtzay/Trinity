plugins {
    `java-library`
    application
}

dependencies {
    implementation(project(":trinity-common"))
    implementation("com.google.code.gson:gson:2.10.1")
    // Trinity runtime dependencies the installer deploys next to the loader
    // library (see InstallerService.deployRuntimeDependency).
    implementation("org.tomlj:tomlj:1.1.1")
    implementation("org.antlr:antlr4-runtime:4.13.1")
}

// Self-contained distribution jar: a real installer cannot assume the
// classpath carries its dependencies.
tasks.register<Jar>("fatJar") {
    group = "build"
    description = "Bundles the installer with its runtime dependencies."
    archiveClassifier.set("all")
    manifest {
        attributes["Main-Class"] = "org.trinityloader.installer.InstallerMain"
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    }) {
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
        exclude("META-INF/services/org.spongepowered.asm.service.IMixinService")
        exclude("module-info.class")
    }
    // Runtime-mod dependency payloads: deployed verbatim into libraries/ by
    // the installer (NOT unpacked - they must stay separate jars to avoid
    // colliding with the game's module layer).
    from(configurations.runtimeClasspath) {
        include("**/tomlj-1.1.1.jar", "**/antlr4-runtime-4.13.1.jar")
        into("payload")
        rename { it }
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.build {
    dependsOn(tasks.named("fatJar"))
}
