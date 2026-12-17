# Build Guide

**Status: Initial guide; exact commands pending M0.**

Prerequisites: Git, supported JDK matching the pinned Gradle toolchain, committed Gradle wrapper and a disposable Paper staging server.

Use the repository wrapper, pin plugins/dependencies and avoid dynamic versions.

Expected task examples once configured: ./gradlew build, ./gradlew test, ./gradlew :core:nexus-core:build, ./gradlew :modules:nexus-skills:build. These paths are illustrative until Gradle settings are committed.

Never test against production data. Release candidates record commit SHA, module versions, Java/Paper versions, test report and known limitations.
