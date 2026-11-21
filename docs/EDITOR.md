# Testing editor behavior

A successful build is reassuring, but it does not tell you everything a developer sees while writing code. Does the editor resolve a generated member? Does it show an error at the right place? An editor test can check those observations from a small piece of source.

## Resolve a reference

Start with an ordinary Kotlin reference:

```kotlin
import dev.knapshots.testing.editor.assertEditor
import org.junit.jupiter.api.Test

class EditorTests {
  @Test fun `resolves a property`() {
    assertEditor("fun length(value: String) = value.length") {
      reference("value.length").resolves()
    }
  }
}
```

The imported-project host creates a temporary project, opens the source in an isolated IDE, and asks the editor to inspect the reference. The test fails if it cannot resolve or if an unexpected error appears. You describe the source and expectation; the host manages the project and IDE session.

Enable editor assertions with `knapshots { editor { } }`, then select an IDE and configure the plugin under test. The [editor setup guide](COMPATIBILITY.md#editor-assertions-in-junit) explains what can be inferred and what must be supplied. Knapshots' release-shaped runner has been tested with its adapter bundled; the first release is still being prepared.

## Check generated declarations

The same assertion becomes especially useful for compiler plugins: compilation may succeed even when the IDE cannot see a generated declaration. Given a plugin that adds `addedMember()` to `@AddMember` classes, you can test what the IDE sees:

```kotlin
assertEditor(
  source = """
    @AddMember class Example
    val model = Example()
    val value = model.addedMember()
  """,
) {
  reference("model.addedMember").resolves()
}
```

The test project must be configured to load the plugin and its IDE integration. The snippet is a separate Kotlin file, so include imports in it when its annotation or other types are in another package. If a generated declaration becomes available asynchronously, use `awaitReferences` to wait for it before inspecting the source:

```kotlin
assertEditor(source, awaitReferences = setOf("model.addedMember")) {
  reference("model.addedMember").resolves()
}
```

Readiness conditions are separate from assertions. Use them for references expected to resolve, not for a reference you are testing as unresolved.

## Check what the editor reports

An input-only `assertEditor(source)` records the editor's diagnostics inline. Review the snapshot and rerun the test to compare it. For a focused check, assert a message and an unresolved reference:

```kotlin
assertEditor("fun read(value: String) = value.missing") {
  diagnostics { error("Unresolved reference", line = 1) }
  reference("value.missing").isUnresolved()
}
```

Unexpected errors fail by default. Diagnostic snapshots, compiler diagnostics, and editor observations are described in [output and diagnostics](PLUGIN-TESTING.md#output-and-diagnostics).

## Check a quick fix

In the optional lightweight IntelliJ fixture, you can record the results of different quick fixes independently:

```kotlin
assertEditor(source) {
  quickFix("Create local variable") {
    fixedSource()
  }
  quickFix("Create field") {
    fixedSource()
  }
}
```

Each fix starts with the original source. Recording writes the fixed-source snapshots and, unless diagnostics are specified separately, the diagnostic snapshot together. A missing or ambiguous description fails; use `line = 2` to restrict the search to one diagnostic line.

Quick-fix support is experimental: it finds actions at diagnostic locations in the lightweight fixture and snapshots the primary file only. Imported-project and multi-file quick fixes are not supported yet. See [IDE build expectations](PLUGIN-TESTING.md#expectations-for-ide-builds) for version-specific editor results.

See the [API reference](api/index.md) for the complete declarations.
