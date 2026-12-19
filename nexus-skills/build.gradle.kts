import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("com.gradleup.shadow")
}

val paperApiVersion = providers.gradleProperty("paperApiVersion").get()
val snakeYamlEngineVersion = providers.gradleProperty("snakeYamlEngineVersion").get()

dependencies {
    // NexusSkills is a separate Paper plugin. It compiles against the single
    // nexus-api copy provided by NexusCore through Paper's join-classpath and
    // must never bundle nexus-api classes in its own JAR.
    compileOnly(project(":nexus-api"))
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    implementation("org.snakeyaml:snakeyaml-engine:$snakeYamlEngineVersion")

    testImplementation(project(":nexus-api"))
    testCompileOnly("io.papermc.paper:paper-api:$paperApiVersion")
    testRuntimeOnly("org.slf4j:slf4j-api:2.0.17")
}

tasks.processResources {
    val version = project.version.toString()
    inputs.property("version", version)
    filesMatching(listOf("paper-plugin.yml", "nexus-module.yml")) {
        expand("version" to version)
    }
}

tasks.named("jar") {
    enabled = false
}

tasks.named<ShadowJar>("shadowJar") {
    archiveClassifier.set("")
    duplicatesStrategy = org.gradle.api.file.DuplicatesStrategy.INCLUDE
    mergeServiceFiles()
    relocate("org.snakeyaml.engine", "io.github.zuyanh445.nexus.skills.libs.snakeyaml.engine")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    from(rootProject.file("THIRD_PARTY_NOTICES.md")) {
        into("META-INF/third-party")
    }
    from(rootProject.file("third_party")) {
        into("META-INF/third-party")
    }
}

tasks.named("assemble") {
    dependsOn(tasks.named("shadowJar"))
}
