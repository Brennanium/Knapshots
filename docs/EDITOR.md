# Testing editor behavior

A successful build is reassuring, but it does not tell you everything a developer sees while writing code. Does the editor resolve a generated member? Does it show an error at the right place? An editor test can check those observations from a small piece of source.

## Record editor diagnostics

Start with a small piece of Kotlin:

```kotlin
assertEditor("fun length(value: String) = value.length")
```

Run the test to record what the editor reports. With no diagnostics, the recorded expectation is `diagnostics("")`. Review it and rerun the test; a new error or warning then shows up as a difference.

The imported-project host creates a temporary project and opens the source in an isolated IDE. Enable editor assertions with `knapshots { editor { } }`, then select an IDE and configure the plugin under test. The [editor setup guide](COMPATIBILITY.md#editor-assertions-in-junit) explains what can be inferred and what must be supplied.

## See diagnostics in context

An input-only assertion can record an error as well as a clean result:

```kotlin
assertEditor("fun read(value: String) = value.missing")
```

For example, the editor may report an unresolved reference. The recorded expectation includes the source and the location of the problem:

```kotlin
assertEditor("fun read(value: String) = value.missing") {
  diagnostics("""
    fun read(value: String) = value.missing
                                    ^
    error: Unresolved reference: missing
    """)
}
```

Diagnostic text and locations come from the selected IDE and its Kotlin plugin, so your recorded result may differ. Rerun the test after reviewing it to check for changes.

## Resolve a reference

A diagnostic snapshot captures what the editor reports. To ask whether a particular reference resolves, add an explicit check:

```kotlin
assertEditor("fun length(value: String) = value.length") {
  reference("value.length").resolves()
}
```

The test fails if the reference cannot resolve or an unexpected error appears.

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

For a focused check, assert a message and an unresolved reference:

```kotlin
assertEditor("fun read(value: String) = value.missing") {
  error("Unresolved reference", line = 1)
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
