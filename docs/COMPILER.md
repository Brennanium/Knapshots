# Testing compiler plugins

A compiler plugin can change whether a program compiles, what diagnostics it produces, and what code runs. A small piece of source is often enough to test those behaviors.

Suppose `@AddMember` adds a function to a class. Start with a small program that uses it:

```kotlin
assertCompiler("""
  @AddMember class Example
  fun use() = Example().addedMember()
""")
```

Run the test. Knapshots compiles the input, records diagnostics and any default FIR or IR captures provided by the host, and fails so you can review what it wrote. Run it again to compare the recorded output. If the plugin changes, the test shows the difference.

For example, a host without default phase captures records a clean diagnostic result like this:

```kotlin
assertCompiler("""
  @AddMember class Example
  fun use() = Example().addedMember()
""") {
  diagnostics("")
}
```

A host that supplies FIR or IR adds those snapshots too. FIR and IR capture depends on the plugin or host providing those outputs; Knapshots does not invent a compiler expansion. Bytecode capture is opt-in.

## Record a diagnostic

An input-only assertion can record a rejected declaration just as easily. Suppose `@Reject` reports an error when it is applied to this class:

```kotlin
assertCompiler("""
  @Reject class Disallowed
""")
```

After the test runs, its recorded diagnostics can show the error next to the source:

```kotlin
assertCompiler("""
  @Reject class Disallowed
""") {
  diagnostics("""
    @Reject class Disallowed
            ^
    error: Fixture rejects Disallowed
    """)
}
```

You do not need `fails()` to record an expected error. The diagnostic message and its location come from the compiler and plugin; if a host cannot report a location, the message still appears in the snapshot. If the host supplies FIR or IR before the compilation fails, those captures can appear alongside the diagnostics.

## Check a specific outcome or diagnostic

When a test needs a narrower contract, use an explicit expectation:

```kotlin
assertCompiler("""
  @Reject class Disallowed
""") {
  error("Fixture rejects Disallowed", line = 1)
}
```

A diagnostic expectation checks the message and location; unexpected errors fail the test. Use `fails()` when compilation failure itself is the behavior to check. Use `diagnostics()` to record the complete diagnostic output, or group several individual expectations in `diagnostics { ... }`. See [output and diagnostics](PLUGIN-TESTING.md#output-and-diagnostics) for recording modes and focused assertions.

## Compile multiple source files

Pass additional source files when the behavior spans files. Each file is compiled in the same test:

```kotlin
assertCompiler(
  source = "val greeting = Person().addedMember()",
  additionalSources = listOf(CompilerSource("Person.kt", """
    @AddMember class Person
  """)),
) {
  succeeds()
}
```

Import `CompilerSource` from `dev.knapshots.testing.compiler`. Specify `fileName` when the primary input needs a particular filename.

## Configure the plugin under test

Apply the Knapshots Gradle plugin as shown in [Getting started](GETTING-STARTED.md). Compiler assertions are included by default. If the project declares a standard `CompilerPluginRegistrar` service in `src/main/resources/META-INF/services`, Knapshots can discover its JAR. Otherwise, configure the artifact:

```kotlin
knapshots {
  compilerPlugin {
    artifact.set(tasks.named<Jar>("jar").flatMap { it.archiveFile })
    id.set("example.compiler-plugin")
    firOption.set("firSnapshot")
    irOption.set("irSnapshot")
  }
}
```

The FIR and IR options are needed only when your plugin supplies those captures. Each snippet is a separate Kotlin file: its dependencies come from the test runtime classpath, and it needs its own imports when referenced types are in another package. See [compiler and editor details](PLUGIN-TESTING.md) for hosts, version-specific expectations, and bytecode inspection.

If the compiler plugin is published as a single self-contained JAR, a test project can resolve it as a dependency:

```kotlin
val testedCompiler = configurations.create("testedCompiler")

dependencies {
  testedCompiler("example:example-compiler:1.0.0") { isTransitive = false }
}

knapshots {
  compilerPlugin {
    artifact.set(layout.file(provider { testedCompiler.singleFile }))
  }
}
```

Use the plugin's actual coordinate and include its annotation or runtime dependencies on the test classpath. The single-file example assumes the compiler JAR includes any dependencies it needs. The plugin ID and capture options are needed when requesting that plugin's FIR or IR captures.

### Choose the Kotlin compiler version

When a Kotlin JVM or Multiplatform plugin is applied, Knapshots selects the same Kotlin compiler version for compiler assertions. To test a different version, configure it explicitly:

```kotlin
knapshots {
  compilerPlugin {
    kotlinVersion.set("2.4.20")
  }
}
```

Knapshots constrains the test runtime's `kotlin-compiler-embeddable` dependency to that version. If dependency resolution loads a different embedded compiler, the default assertion reports the mismatch rather than silently testing the wrong version. For a custom host that uses a different compiler, use the explicit host and compiler-version overload. The version in an assertion failure and in version-specific expectations is the compiler that actually ran. When no Kotlin Gradle plugin is present, the embedded compiler supplied by Knapshots is used unless a version is set explicitly. Selecting a compiler version does not guarantee that the plugin under test supports it.

A successful compiler test doesn't establish what an IDE displays. To test resolution and diagnostics in an editor, continue with [testing editor behavior](EDITOR.md).

See the [API reference](api/index.md) for the complete declarations.
