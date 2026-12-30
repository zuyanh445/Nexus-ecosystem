pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

rootProject.name = "nexus-ecosystem"

include(
    "nexus-api",
    "nexus-common",
    "nexus-paper",
    "nexus-core",
    "nexus-skills",
    "nexus-combat",
    "nexus-mobs",
)
