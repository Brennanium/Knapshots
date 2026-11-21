# Testing compiler plugins

A compiler plugin can change whether a program compiles, what diagnostics it produces, and what code runs. A small piece of source is often enough to test those behaviors.

Suppose `@AddMember` adds a function to a class. This test asks the compiler to type-check a call to that generated function:

```kotlin
import dev.knapshots.testing.compiler.assertCompiler
import org.junit.jupiter.api.Test

class PluginTests {
  @Test fun `generated member is available`() {
    assertCompiler("""
      @AddMember class Example
      fun use() = Example().addedMember()
    """) {
      succeeds()
    }
  }
}
```

If the member is absent or has the wrong type, compilation fails and the test tells you why. The test exercises the compiler plugin rather than comparing a handwritten imitation of its behavior.

## Check what the compiler reports

When the plugin rejects a declaration, check the diagnostic too:

```kotlin
assertCompiler("""
  @Reject class Disallowed
""") {
  fails()
  diagnostics { error("This declaration is not supported", line = 1) }
}
```

A diagnostic expectation checks the message and location; unexpected errors fail the test. If you want to review the complete diagnostics rather than match one message, use `diagnostics()` and run the test. Knapshots records the source and diagnostics inline for the next run.

## Record compiler output

An input-only assertion records diagnostics and the FIR or IR captures made available by the configured host:

```kotlin
assertCompiler("""
  @AddMember class Example
""")
```

Run the test, review the recorded expectations, and run it again. Later changes are compared with those expectations. FIR and IR capture depends on the plugin or host providing those outputs; Knapshots does not invent a compiler expansion. Bytecode capture is opt-in. See [output and diagnostics](PLUGIN-TESTING.md#output-and-diagnostics) for recording modes and focused assertions.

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
