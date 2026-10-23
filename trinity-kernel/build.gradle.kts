dependencies {
    implementation(project(":trinity-common"))
    implementation(project(":trinity-discovery"))
    implementation(project(":trinity-remapper"))
    implementation(project(":trinity-bridges:fabric-bridge"))
    implementation(project(":trinity-doctor"))
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
}
