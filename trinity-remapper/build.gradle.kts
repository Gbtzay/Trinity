import groovy.json.JsonSlurper
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

val mappingInputs = configurations.create("mappingInputs") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    implementation(project(":trinity-common"))
    implementation("net.fabricmc:tiny-remapper:0.10.4")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
    mappingInputs("net.fabricmc:intermediary:1.21.1")
}

// ---------------------------------------------------------------------------
// Full intermediary -> Mojmap mapping generation (M1)
// ---------------------------------------------------------------------------

val mojangCacheDir = layout.buildDirectory.dir("mapping-cache")
val generatedResources = layout.buildDirectory.dir("generated/resources")
val fullMappingFile = generatedResources.map { it.file("mappings/1.21.1-intermediary-to-mojmap-full.tiny") }
val reversedMappingFile = generatedResources.map { it.file("mappings/1.21.1-mojmap-to-intermediary.tiny") }
val intermediaryJar = mojangCacheDir.map { it.file("intermediary.jar") }
val clientMappings = mojangCacheDir.map { it.file("client.txt") }
val serverMappings = mojangCacheDir.map { it.file("server.txt") }

/** Fetches a URL honouring the JVM proxy settings, with timeouts. */
fun fetch(url: String, target: File) {
    if (target.exists() && target.length() > 0) {
        return
    }
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 30_000
    connection.readTimeout = 120_000
    connection.instanceFollowRedirects = true
    if (connection.responseCode !in 200..299) {
        throw GradleException("Fetching $url failed: HTTP ${connection.responseCode}")
    }
    target.parentFile.mkdirs()
    connection.inputStream.use { input ->
        target.outputStream().use { output -> input.copyTo(output) }
    }
    println("[FullMappings] downloaded ${target.name} (${target.length()} bytes)")
}

val downloadMappingInputs = tasks.register("downloadMappingInputs") {
    group = "trinity"
    description = "Fetches intermediary mappings and Mojang ProGuard mappings (cached)."
    inputs.files(mappingInputs)
    outputs.files(intermediaryJar, clientMappings, serverMappings)
    doLast {
        // 1. Cache the intermediary artifact jar as-is (extraction happens in
        //    the generator, which lives on the main source set).
        val resolved = mappingInputs.singleFile
        intermediaryJar.get().asFile.parentFile.mkdirs()
        resolved.copyTo(intermediaryJar.get().asFile, overwrite = true)

        // 2. Mojang client/server mappings via the version manifest.
        val manifestUrl = URI("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json").toURL()
        @Suppress("UNCHECKED_CAST")
        val versions = (JsonSlurper().parseText(manifestUrl.readText()) as Map<String, Any>)["versions"] as List<Map<String, Any>>
        val entry = versions.firstOrNull { it["id"] == "1.21.1" }
            ?: throw GradleException("1.21.1 not found in the Mojang version manifest")
        val versionUrl = URI(entry["url"].toString()).toURL()
        @Suppress("UNCHECKED_CAST")
        val downloads = (JsonSlurper().parseText(versionUrl.readText()) as Map<String, Any>)["downloads"] as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val clientUrl = (downloads["client_mappings"] as Map<String, Any>)["url"].toString()
        @Suppress("UNCHECKED_CAST")
        val serverUrl = (downloads["server_mappings"] as Map<String, Any>)["url"].toString()
        fetch(clientUrl, clientMappings.get().asFile)
        fetch(serverUrl, serverMappings.get().asFile)
    }
}

val generateFullMappings = tasks.register("generateFullMappings", JavaExec::class) {
    group = "trinity"
    description = "Merges intermediary and Mojang mappings into the full tiny file."
    dependsOn(downloadMappingInputs, tasks.compileJava)
    mainClass.set("org.trinityloader.remapper.engine.FullMappingGenerator")
    // Compile class + classes output only: pulling in the full runtime
    // classpath (with processed resources) would create a dependency cycle.
    classpath = files(
        sourceSets.main.get().compileClasspath,
        sourceSets.main.get().java.classesDirectory
    )
    args = listOf(
        intermediaryJar.get().asFile.absolutePath,
        clientMappings.get().asFile.absolutePath,
        serverMappings.get().asFile.absolutePath,
        fullMappingFile.get().asFile.absolutePath,
        reversedMappingFile.get().asFile.absolutePath
    )
    inputs.files(intermediaryJar, clientMappings, serverMappings)
    outputs.files(fullMappingFile, reversedMappingFile)
    // The merge is memory-hungry (hundreds of thousands of members).
    maxHeapSize = "2g"
}

// The full mapping ships as a module resource (the embedded subset stays as
// the offline fallback for BuiltinMappingResolver).
sourceSets.main {
    resources.srcDir(generatedResources)
}

tasks.processResources {
    dependsOn(generateFullMappings)
}

tasks.withType<Test>().configureEach {
    dependsOn(generateFullMappings)
}

// Official (obfuscated) jars remapped to intermediary: TinyRemapper resolves
// member mappings through the hierarchy, which requires the game classes in
// the SAME namespace as the mod input. The native official->intermediary
// mapping is conflict-free ground truth.
val officialClientJar = mojangCacheDir.map { it.file("official-client.jar") }
val officialServerJar = mojangCacheDir.map { it.file("official-server.jar") }
val intermediaryGameJars = mojangCacheDir.map { it.file("game-intermediary") }

tasks.register("downloadOfficialJars") {
    group = "trinity"
    description = "Downloads the official (obfuscated) client/server jars (cached)."
    outputs.files(officialClientJar, officialServerJar)
    doLast {
        val manifestUrl = URI("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json").toURL()
        @Suppress("UNCHECKED_CAST")
        val versions = (JsonSlurper().parseText(manifestUrl.readText()) as Map<String, Any>)["versions"] as List<Map<String, Any>>
        val entry = versions.firstOrNull { it["id"] == "1.21.1" }
            ?: throw GradleException("1.21.1 not found in the Mojang version manifest")
        val versionUrl = URI(entry["url"].toString()).toURL()
        @Suppress("UNCHECKED_CAST")
        val downloads = (JsonSlurper().parseText(versionUrl.readText()) as Map<String, Any>)["downloads"] as Map<String, Any>
        @Suppress("UNCHECKED_CAST")
        val clientUrl = (downloads["client"] as Map<String, Any>)["url"].toString()
        @Suppress("UNCHECKED_CAST")
        val serverUrl = (downloads["server"] as Map<String, Any>)["url"].toString()
        fetch(clientUrl, officialClientJar.get().asFile)
        fetch(serverUrl, officialServerJar.get().asFile)
    }
}

tasks.register("buildIntermediaryGameJars", JavaExec::class) {
    group = "trinity"
    description = "Remaps the official jars to intermediary names for the remapper classpath."
    dependsOn(tasks.compileJava, "downloadOfficialJars", downloadMappingInputs)
    mainClass.set("org.trinityloader.remapper.engine.IntermediaryGameJarBuilder")
    classpath = files(
        sourceSets.main.get().compileClasspath,
        sourceSets.main.get().java.classesDirectory
    )
    args = listOf(
        intermediaryJar.get().asFile.absolutePath,       // official->intermediary ground truth (v1)
        officialClientJar.get().asFile.absolutePath,
        officialServerJar.get().asFile.absolutePath,
        intermediaryGameJars.get().asFile.absolutePath   // output dir
    )
    inputs.files(intermediaryJar, officialClientJar, officialServerJar)
    outputs.dir(intermediaryGameJars)
    maxHeapSize = "4g"
}
