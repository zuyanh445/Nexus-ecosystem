# Third-Party Notices

NexusCore M0 bundles these third-party libraries in `nexus-core-0.1.0-SNAPSHOT.jar`.
This file does not choose a license for the Nexus Ecosystem project itself.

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

## SnakeYAML Engine

- Artifact: `org.snakeyaml:snakeyaml-engine:3.2`
- Project: https://codeberg.org/snakeyaml/snakeyaml-engine
- License: Apache License 2.0
- License text: `third_party/LICENSE-APACHE-2.0.txt`

## Not bundled

- The Paper API and all its transitive dependencies are `compileOnly` for build
  and test compilation. They are not bundled into the NexusCore JAR.
- SLF4J API is provided by the Paper server at runtime and is not bundled into
  the NexusCore JAR.
- JUnit is a test-only dependency and is not bundled into the NexusCore JAR.
