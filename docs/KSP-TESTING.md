# Testing KSP processors

A processor may generate several declarations from a single annotation. A test can check all of that output without opening the generated files or writing an assertion for each declaration.

Suppose your processor generates a greeting object for a class annotated with `@AddGreeting`. Start with the source it should process:

```kotlin
import dev.knapshots.testing.ksp.assertKsp
import org.junit.jupiter.api.Test

class GreetingProcessorTest {
  @Test fun `generates a greeting`() {
    assertKsp("""
      @AddGreeting class Example
    """)
  }
}
```

Run the test. Knapshots runs the processor in a temporary Kotlin project, records the generated source and diagnostics in the test, and fails so you can review the result. For example, the recorded assertion might look like this:

```kotlin
assertKsp("""
  @AddGreeting class Example
""") {
  generated("""
    // FILE: kotlin/ExampleGreeting.kt
    object ExampleGreeting {
      fun greet(): String = "Hello, Example!"
    }
    """)
  diagnostics("")
}
```

Here the empty diagnostic snapshot means the processor reported no diagnostics. The recorded expectation includes each generated file's path as well as its contents. Run the test again to compare them. A changed declaration, a renamed file, or an unexpected extra file now produces a failure with a diff. The output above is from an example processor; your snapshot contains whatever your own processor generates.

## Check a diagnostic

Generated source is only half of the contract. If an annotation is used on the wrong declaration, the processor might report an error. You can check that message and its location without specifying every other detail:

```kotlin
assertKsp("""
  @AddGreeting fun unsupported() = Unit
""") {
  error("@AddGreeting requires a class", line = 1)
}
```

The diagnostic expectation checks the message and line; an unexpected error fails the assertion. Use `fails()` when the compilation outcome itself is what you want to check. A line without a file refers to the first source. Use `file = "Other.kt"` for a diagnostic in an additional source file.

You can also record the complete diagnostic instead of choosing a message to match. Start with an input-only assertion:

```kotlin
assertKsp("""
  @AddGreeting fun unsupported() = Unit
""")
```

After recording, the diagnostic is shown alongside the source that produced it:

```kotlin
assertKsp("""
  @AddGreeting fun unsupported() = Unit
""") {
  generated("")
  diagnostics("""
    @AddGreeting fun unsupported() = Unit
    error: @AddGreeting requires a class
    """)
}
```

The exact output depends on the processor and the location information it supplies. Use `diagnostics()` inside a block to record just the diagnostic snapshot. The [recording guide](PLUGIN-TESTING.md#output-and-diagnostics) explains how to re-record an expectation.

If a processor or build reports information that is not available as a structured diagnostic, `outputContains("text")` checks the process output. Prefer `error(...)` or `warning(...)` when the message is available as a diagnostic.

## Run generated code

A snapshot can show what a processor wrote; executing the result checks that the generated code also works with its caller:

```kotlin
assertKsp(
  source = """
    @AddGreeting class Example
    fun main() { check(ExampleGreeting.greet() == "Hello, Example!") }
  """,
  mainClass = "MainKt",
) {
  succeeds()
}
```

The temporary project compiles the generated source with the input and runs the named entry point. Use the fully qualified class name when the file declares a package. Execution is checked separately from compilation; `executionSucceeds = false` expects the entry point to fail.

## Supply the processor

The [getting-started setup](GETTING-STARTED.md) includes KSP assertions by default. When the project registers a `SymbolProcessorProvider` through the standard service file, the Gradle plugin can discover its JAR and runtime dependencies, including a single JVM target in a Kotlin Multiplatform project. If there are multiple JVM targets, select the processor classpath explicitly so the target is unambiguous. Each snippet is a separate Kotlin file: its dependencies come from the test runtime classpath, and it needs its own imports when referenced types are in another package.

If the processor is in another project, provide its artifact and runtime dependencies:

```kotlin
val processorUnderTest by configurations.creating

dependencies {
  add(processorUnderTest.name, project(":processor"))
}

knapshots {
  ksp {
    processorClasspath.from(processorUnderTest)
  }
}
```

Knapshots takes the KSP version from `libs.versions.ksp` when available; otherwise it uses the version tested with Knapshots. Set `version` inside `ksp { ... }` to override it. The test Kotlin version comes from the applied Kotlin plugin or version catalog when available.

## Add files and dependencies

A processor often needs to inspect types defined elsewhere. `additionalSources` supplies more named source files in the same compilation. `dependencies` supplies separately compiled JVM modules, allowing the processor to inspect their binary metadata. `processorProjects` can build and register test-owned processors. The [test fixtures guide](TEST-FIXTURES.md) describes how Knapshots exercises these cases.

The built-in host collects generated Kotlin and Java sources. It does not yet snapshot generated resources or model arbitrary multiplatform Gradle projects.

## Expectations for different compiler versions

When a processor's output differs between Kotlin versions, record a shared expectation and version-specific alternatives:

```kotlin
assertKsp(source) {
  generated {
    default()
    versioned("2.5.*")
  }
  diagnostics {
    default()
    versioned("2.5.*")
  }
}
```

A recording run fills only the placeholder selected by the compiler running the test. Unselected placeholders remain available for later runs. [Compiler and editor details](PLUGIN-TESTING.md#expectations-for-different-kotlin-versions) explains selector precedence and how to group version-specific expectations.

See the [API reference](api/index.md) for the complete declarations.
