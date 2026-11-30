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

A successful compiler test doesn't establish what an IDE displays. To test resolution and diagnostics in an editor, continue with [testing editor behavior](EDITOR.md).

See the [API reference](api/index.md) for the complete declarations.
