# Third-Party Notices

Nexus Ecosystem M1 deployable JARs bundle these third-party libraries:

- `nexus-core-0.1.0-SNAPSHOT.jar`: SQLite JDBC and SnakeYAML Engine (relocated to `io.github.zuyanh445.nexus.libs.snakeyaml`).
- `nexus-skills-0.1.0-SNAPSHOT.jar`: SnakeYAML Engine (relocated to `io.github.zuyanh445.nexus.skills.libs.snakeyaml.engine`).

This file does not choose a license for the Nexus Ecosystem project itself. Both JARs include this notice and the `third_party/` license files under `META-INF/third-party/`.

## SQLite JDBC

- Artifact: `org.xerial:sqlite-jdbc:3.55.0.0`
- Project: https://github.com/xerial/sqlite-jdbc
- License: Apache License 2.0
- Additional notice: SQLite JDBC includes work derived from Zentus. The Zentus
  license text is included in `META-INF/maven/org.xerial/sqlite-jdbc/LICENSE.zentus`
  inside the SQLite JDBC JAR and in `third_party/SQLITE-JDBC-LICENSE.zentus` in
  this repository and shaded JAR. The Apache License 2.0 text is included in
  `third_party/LICENSE-APACHE-2.0.txt` and inside the SQLite JDBC JAR.
- SQLite itself is in the public domain: https://www.sqlite.org/copyright.html
- Bundled only in the NexusCore JAR.

## SnakeYAML Engine

- Artifact: `org.snakeyaml:snakeyaml-engine:3.2`
- Project: https://codeberg.org/snakeyaml/snakeyaml-engine
- License: Apache License 2.0
- License text: `third_party/LICENSE-APACHE-2.0.txt`
- Bundled in NexusCore and NexusSkills in separate relocated packages so the two
  plugins do not conflict on the classpath.

## Not bundled

- The Paper API and all its transitive dependencies are `compileOnly` for build
  and test compilation. They are not bundled into either deployable JAR.
- SLF4J API is provided by the Paper server at runtime and is not bundled into
  either deployable JAR.
- JUnit is a test-only dependency and is not bundled into either deployable JAR.
- `nexus-api` is not bundled into the NexusSkills JAR; NexusCore provides the
  single copy through Paper's `join-classpath` dependency.
