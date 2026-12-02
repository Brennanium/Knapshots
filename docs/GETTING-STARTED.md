# Getting started

Add Knapshots to a test project to record and compare values, compiler output, KSP-generated source, or editor observations.

## Add Knapshots

Knapshots runs on JDK 17 or newer. Ensure Maven Central is available for both Gradle plugins and project dependencies in `settings.gradle.kts`:

```kotlin
pluginManagement {
  repositories {
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositories { mavenCentral() }
}
```

Apply the Knapshots Gradle plugin:

```kotlin
plugins {
  kotlin("jvm") version "2.4.21"
  id("io.github.brennanium.knapshots") version "0.1.0"
}

dependencies {
  testImplementation(kotlin("test"))
  testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}

tasks.test { useJUnitPlatform() }
```

In a Kotlin Multiplatform project, apply the same plugin and configure a JVM target. Knapshots adds its JVM testing dependencies to that target’s test configuration; common and Native tests are not changed.

By default the plugin adds snapshots, compiler assertions, and KSP assertions to the test classpath. To choose only some of these, call the desired functions. The first explicit selection replaces the default set:

```kotlin
import dev.knapshots.testing.snapshot.SnapshotRecording

knapshots {
  // Select snapshots and compiler assertions; KSP is excluded in this example.
  snapshots()
  compiler()
  recording.set(SnapshotRecording.NONE)
}
```

`ksp { ... }` also selects KSP. KSP depends on the compiler and snapshot modules, and compiler assertions depend on snapshots, so selecting a feature includes its transitive dependencies. Other settings, such as `recording`, do not change the selected features.

Editor assertions are independent of that selection. `editor { ... }` enables the JUnit integration and the IDE runner; use `enabled.set(false)` inside it to disable them. The default snapshot, compiler, and KSP selection remains in effect unless those features are explicitly selected.

```kotlin
knapshots {
  editor {
    gradlePlugin { id.set("example.gradle-plugin") }
    // Configure the IDE integration required by the plugin under test.
  }
}
```

The editor runner requires an IDE and, for KEFS-based plugins, the appropriate KEFS configuration and IDE compiler-plugin artifact. Compatibility tasks can provision selected IDEs. See [editor setup](COMPATIBILITY.md#editor-assertions-in-junit) for the current requirements.

To manage dependencies manually, set `automaticallyAddDependencies.set(false)` and add the desired modules yourself. You can also use `knapshots-snapshots` without applying the Gradle plugin.

## Test a compiler plugin

When a compiler plugin registers a `CompilerPluginRegistrar` using the standard service file, Knapshots can discover its JAR in the current project or an unambiguous module in the same build. Start with the source you want to check:

```kotlin
assertCompiler("""
  @AddMember class Example
  fun use() = Example().addedMember()
""")
```

Run the test, review the recorded diagnostics and available compiler output, and rerun it to compare them. The [compiler guide](COMPILER.md) shows the result and how to check specific diagnostics. It also explains how to configure an artifact or capture options when they cannot be inferred.

## Test a KSP processor

If the project registers a `SymbolProcessorProvider` in the standard service file, Knapshots discovers its JAR and runtime dependencies. For a processor that handles `@AddGreeting`, write:

```kotlin
assertKsp("""
  @AddGreeting class Example
""")
```

Run the test to record generated source and diagnostics inline, review the result, and rerun it. The [KSP guide](KSP-TESTING.md) covers processors in other projects and version overrides. The Gradle plugin supplies TestKit for Gradle-backed hosts; without the plugin, add `testRuntimeOnly(gradleTestKit())`.

## Test editor behavior

[Editor assertions](EDITOR.md) check diagnostics and reference resolution in an IDE. The editor runner includes the Knapshots IDE adapter. The [editor setup guide](COMPATIBILITY.md#editor-assertions-in-junit) describes the current requirements.
