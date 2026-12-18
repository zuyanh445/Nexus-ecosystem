// Paper-specific adapter library. This project is not a deployable plugin JAR.
dependencies {
    compileOnly("io.papermc.paper:paper-api:${providers.gradleProperty("paperApiVersion").get()}")
}
