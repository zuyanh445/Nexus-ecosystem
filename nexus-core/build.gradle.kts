import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    id("com.gradleup.shadow")
}

val paperApiVersion = providers.gradleProperty("paperApiVersion").get()
val sqliteVersion = providers.gradleProperty("sqliteVersion").get()

dependencies {
    implementation(project(":nexus-api"))
    implementation(project(":nexus-common"))
    implementation(project(":nexus-paper"))
    implementation("org.xerial:sqlite-jdbc:$sqliteVersion") {
        // Paper provides SLF4J at runtime. Do not duplicate its API in the plugin JAR.
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    compileOnly("io.papermc.paper:paper-api:$paperApiVersion")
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
    relocate("org.snakeyaml.engine", "io.github.zuyanh445.nexus.libs.snakeyaml.engine")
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
