plugins {
    `java-library`
}

allprojects {
    group = "org.trinityloader"
    version = "1.0.0-rc.1"

    repositories {
        mavenCentral()
        maven {
            name = "Fabric"
            url = uri("https://maven.fabricmc.net/")
        }
        maven {
            name = "NeoForged"
            url = uri("https://maven.neoforged.net/releases")
        }
        maven {
            name = "SpongePowered"
            url = uri("https://repo.spongepowered.org/repository/maven-public/")
        }
    }
}

subprojects {
    apply(plugin = "java-library")

    java {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(24))
        }
    }

    dependencies {
        testImplementation("org.junit.jupiter:junit-jupiter-api:5.11.2")
        testImplementation("org.junit.jupiter:junit-jupiter-params:5.11.2")
        testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.2")
        testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.11.2")
        testImplementation("org.assertj:assertj-core:3.26.3")
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(21)
    }

    tasks.withType<Jar>().configureEach {
        from(rootProject.file("LICENSE")) {
            into("META-INF")
            rename { "LICENSE-Trinity.txt" }
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}
