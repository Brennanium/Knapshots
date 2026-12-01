# Compatibility orchestration

The Gradle entry points select toolchains per invocation:

```shell
./gradlew editorCompatibility --ide-version 2026.2.2.8
./gradlew compilerCompatibility --kotlin-version 2.4.20,2.4.21,'2.5.0-dev*' --platform jvm
```

To use an existing installation locally, pass its path instead of a version:

```shell
./gradlew editorCompatibility --ide-path "/Applications/Android Studio.app"
```

Knapshots reads the IDE build from its product metadata and looks up the corresponding Android Studio release, so version-specific editor expectations use that installation's actual version. You can also pass `--ide-version`; the selected release must match the local build. Release metadata is currently looked up from the Android Studio feed even for a local installation.

Downloaded IDE archives are cached under the Gradle user home at `caches/knapshots/ide-distributions` and checked against the official SHA-256 before each reuse. Set `-Pknapshots.ideCache=/path/to/cache`, `KNAPSHOTS_IDE_CACHE`, or `knapshotsCompatibility { ideCache.set(...) }` to choose another directory. Removing an archive causes it to be downloaded again; an invalid checksum causes it to be replaced. Archives are reused, but Linux distributions are extracted and macOS images are mounted for each run.

These tasks are experimental. By default, compiler compatibility runs the current project's JVM `test` task for each selected Kotlin version. It selects the Kotlin Gradle plugin version in the tested build, verifies the version actually loaded, and requires at least one test to run. The test task runs again for each entry. Set `knapshotsCompatibility.compilerTestTask` to an absolute Gradle task path when the tests use another task, for example `":compiler-tests:test"`.

The default runner changes Kotlin plugin requests in the current Gradle build; it does not rewrite separately included builds or arbitrary version strings in build scripts. Gradle can reject an override when multiple modules each explicitly declare a Kotlin plugin version; centralize the plugin version or use a custom driver for that build. The tests determine what behavior is checked. A compiler-plugin test checks that plugin only when the test loads it. The default runner supports JVM tests; use a custom compiler driver for Native or other project-specific checks.

Editor compatibility runs the current project's `test` task with the selected IDE and, when configured, KEFS. Set `knapshotsCompatibility.editorTestTask` to select a different Gradle test task. Custom executable drivers remain available for projects that need additional preparation. Compiler selectors accept comma-separated lists and repeated `--kotlin-version` options, including dev families such as `2.5.0-dev*`. Quote wildcard selectors to prevent shell expansion. The report records the concrete version selected; duplicate resolved versions run once. IDE selectors accept a full version or build and `latest-stable`.

Compiler and editor compatibility are independent dimensions. Compiler compatibility reports the actual Kotlin version and test result, or delegates to the configured custom driver. Editor compatibility resolves an Android Studio release, verifies its official download checksum, and runs the test task or custom editor driver. Its report records the actual IDE build; when KEFS discovery is enabled it also records the IDE compiler version. A local IDE override must match the selected build.

Apply `io.github.brennanium.knapshots`. For custom preparation, configure an executable driver:

```kotlin
knapshotsCompatibility {
  compilerDriver.set(layout.projectDirectory.file("scripts/compiler-driver"))
  editorDriver.set(layout.projectDirectory.file("scripts/editor-driver"))
  useKefs.set(true) // optional; for a KEFS-based compiler plugin
  useXvfb.set(true) // optional; for Linux runners with xvfb-run installed
  driverEnvironment.put("EXAMPLE_CHECKOUT", "/path/to/checkout") // optional
}
```

To run several variations of the same test task, define named scenarios:

```kotlin
knapshotsCompatibility {
  editorScenarios.put("enabled", listOf("-Pexample.mode=enabled"))
  editorScenarios.put("disabled", listOf("-Pexample.mode=disabled"))
}
```

Each scenario runs the test task with its arguments and appears separately in the JSON report. The resolved IDE, KEFS archive, release metadata, and IDE Kotlin compiler version are passed to each invocation. A failure stops the run and is recorded in the report. When the project needs to build its IDE-compatible artifact before the tests, configure `editorPreparationTasks` with the Gradle tasks that build it. Knapshots runs them once after resolving the IDE and passes `KNAPSHOTS_IDE_PATH`, `KNAPSHOTS_IDE_KOTLIN_VERSION`, `KNAPSHOTS_KEFS_VERSION`, when KEFS is enabled, along with the release metadata, to the preparation process. A failed preparation stops the run. When a CI matrix supplies an already prepared candidate, pass `--skip-preparation` to test that exact artifact without rebuilding it. Project-specific artifact build tasks are still responsible for producing the plugin; the compatibility runner handles their orchestration.

The default Gradle launcher verifies that at least one test actually ran in each scenario; a successful build with all tests skipped or no test sources fails. It reruns the selected test task for each scenario. Optionally configure `scenarioJUnitXml` to retain and validate a particular JUnit report under `build/reports/knapshots/scenarios/<name>/`. In that stricter mode Knapshots removes the previous report and rejects missing, empty, skipped, or failed results. Custom drivers remain responsible for reporting their own test results.

The compiler driver receives `--kotlin-version <resolved version>` and, when selected, `--platform <comma-separated platforms>`. It can report individual checks by printing `KNAPSHOTS_CHECK <name> passed`, `failed`, or `not-run`; Knapshots writes their results to `build/reports/knapshots/compiler-compatibility.json`. A custom editor driver receives `--ide-path <validated installation>`. Without one, the task invokes the project’s Gradle wrapper and passes the IDE and release metadata to its test process. With KEFS enabled, the editor driver also receives `--ide-kotlin-version` and the selected `--kefs-version`. A nonzero exit code fails the task. The IDE task resolves the official feed, caches the SHA-256-verified archive, and provisions a temporary installation. `idePath` and `releaseFeed` are optional overrides; the supplied IDE must match the selected build.

The task writes `build/reports/knapshots/editor-compatibility.json` with the resolved release, result, and any selected KEFS/compiler versions. Its opt-in KEFS discovery selects a compatible Marketplace release and reads its mapping for Android Studio's special compiler versions; the default launcher passes the KEFS archive and version to the tests; a custom driver is responsible for forwarding its configuration.

The compatibility matrix tests a specific candidate against specific versions. A successful result records the selected IDE build and does not imply that every release in the same family is compatible. Quail 4 and Rabbit 1 and 2 have passed earlier bundled-adapter smoke tests. A local release-shaped adapter passed independent Rabbit 2 tests. A Quail 4 KPaths consumer resolved generated references after a targeted PSI refresh, but the IDE still reported exceptions in its inlay and inspection processing for a nested sealed-case declaration. Compatibility also depends on the plugin under test, so verify each combination. Stingray has passed exploratory local tests without KEFS; its KEFS integration is not yet verified.

## Collecting scenario reports

For drivers that run a Gradle test for each editor scenario, configure the test's JUnit XML:

```kotlin
knapshotsCompatibility {
  scenarioJUnitXml.set(layout.projectDirectory.file("build/test-results/test/TEST-example.EditorTest.xml"))
}
```

```shell
./gradlew collectEditorScenario --scenario enabled
```

The task copies the XML to `build/reports/knapshots/scenarios/enabled/junit.xml` before checking that at least one test ran and none failed or were skipped. Run the collector even when the test command fails to preserve its report; clear the old test XML before each test invocation so a failed launch cannot be mistaken for a fresh result.

An editor host can set `reportDirectory` to retain each inspection's request and response, independently of temporary-project retention. On failure, the host also collects the IDE process log and the relative paths supplied through `failureReportFiles`. A driver can place these files in the scenario's `inspections` directory and upload `build/reports/knapshots` as a CI artifact. The failure paths are relative to the temporary inspection directory.

## Editor assertions in JUnit

For the roles of Gradle, compiler, and IDE plugins, see [Testing compiler plugins](PLUGIN-TESTING.md).

For a compiler plugin packaged as a DevKit multi-version JAR, enable editor assertions and KEFS in Gradle:

```kotlin
knapshots {
  editor {
    gradlePlugin { id.set("example.gradle-plugin") }
    idePlugin { kefs { } }
  }
}

knapshotsCompatibility { useKefs.set(true) }
```

Run the compatibility task with the Android Studio version to test:

```bash
./gradlew editorCompatibility --ide-version 2026.2.2.8
```

The task provisions the IDE and a compatible KEFS version, then runs the configured test task. The test project must be able to resolve the Gradle plugin and its dependencies; use a repository or the project's publication preparation tasks as needed. You can reuse an installed IDE with `--ide-path` as shown above.

For direct JUnit runs, supply the IDE and compatible KEFS archive explicitly. Plugins distributed with a separate IDE artifact can also configure its coordinate and repository:

```kotlin
knapshots {
  editor {
    gradlePlugin { id.set("example.gradle-plugin") }
    idePlugin {
      kefs {
        version.set("0.5.0-262")
        archive.set(file("/path/to/kefs.zip"))
        idePlugin.set("example:example-compiler-plugin-jvm")
        repository.set(layout.projectDirectory.dir("build/ide-maven"))
      }
    }
  }
  idePath.set(file("/path/to/Android Studio.app"))
}
```

The Gradle plugin enables JUnit extension discovery; tests can call `assertEditor(source) { ... }` without a host argument. `editor { ... }` enables editor testing without altering the selected snapshot, compiler, or KSP features; set `enabled` to `false` to disable it.

The editor runner includes the Knapshots adapter. A multi-version compiler plugin built with the Kotlin Compiler Plugin DevKit can carry its IDE-compatible implementations in the same JAR; KEFS discovers that JAR from the test project without a separate IDE artifact repository. Other compiler plugins may provide their IDE-compatible artifact through an IDE repository. `idePath` can also be supplied with `KNAPSHOTS_IDE_PATH`. Choose a KEFS version and archive compatible with the selected IDE. The plugin ID tells the generated Gradle project which plugin to apply. The KEFS `idePlugin` identifies the IDE artifact that KEFS loads, written as Maven group and artifact (`group:artifact`), without a version.

Knapshots uses the test task's runtime classpath as the generated project's dependencies. It takes the Kotlin version from the applied Kotlin JVM plugin when available, falling back to the `libs` version catalog's `kotlin` entry, and takes the plugin version from the Gradle project version; each can be overridden explicitly. Projects with a separate consumer classpath or a plugin version unrelated to their project version should configure those values explicitly. When the project declares exactly one Gradle plugin using `java-gradle-plugin`, Knapshots can also infer its ID, so the `gradlePlugin` block can be omitted. If there are multiple declarations, select the plugin explicitly. For the current KEFS lookup, Knapshots can infer the IDE artifact from an already applied Kotlin compiler Gradle plugin. A separately named IDE artifact requires an additional mapping and is not yet supported by this default lookup.

### How KEFS selects the IDE plugin

KEFS is the first IDE plugin integration exercised by Knapshots. The temporary project's Gradle plugin loads the compiler plugin. Knapshots installs KEFS in the isolated IDE sandbox. For a DevKit multi-version compiler plugin, KEFS discovers the compatible implementation in that same JAR, so `idePlugin { kefs { } }` needs no separate artifact repository. This requires a KEFS version and IDE build supported by the bundled plugin.

For plugins that distribute a separate IDE-compatible replacement, Knapshots configures the KEFS repository and artifact name in the generated project's settings, and KEFS looks up the replacement when Android Studio analyzes the project.

For the separate-artifact approach, with KEFS' default lookup, the build and IDE JARs must use the same Maven group and artifact name so KEFS can associate them. They are different builds: the build JAR targets the project's Kotlin compiler, while the IDE JAR targets the IDE's bundled Kotlin compiler. The IDE repository's versions combine the IDE Kotlin compiler version and library version. For example, with library version `0.1.0` and IDE compiler version `2.4.20-ij262-52`, the IDE artifact version is `2.4.20-ij262-52-0.1.0`. A different artifact name needs a verified mapping; specifying a different name alone does not make KEFS match it.

For an IDE plugin published to a remote Maven repository, use a URL instead of a local directory:

```kotlin
knapshots {
  editor {
    idePlugin {
      kefs {
        repositoryUrl.set("https://example.com/ide-maven")
      }
    }
  }
}
```

Use either `repository` or `repositoryUrl`, not both. The URL identifies the repository containing the plugin under test's IDE-compatible artifact; it is separate from the Knapshots adapter bundled with the runner.

The compatibility orchestrator supplies the selected IDE and, when KEFS is enabled, its downloaded archive to the editor driver. The direct launcher installs the bundled Knapshots adapter and KEFS in an isolated IDE sandbox. An explicit `adapterArchive` can override the bundle. The test project's Gradle wrapper is used by default. The direct launcher has also been exercised from a separate consumer project.

The bundled adapter is distributed with the editor runner. The previous Gradle-based launcher remains available through `knapshots.ideRunnerRoot`. Project-specific drivers can prepare their compiler-plugin artifacts and pass configuration to their tests.

The provider is initialized only when a test calls `assertEditor`. Without the compatibility plugin, enable JUnit's `junit.jupiter.extensions.autodetection.enabled` setting yourself.
