# Snapshot testing

A snapshot test compares a value in a form that is easy to read. Instead of checking each part of a generated message separately, compare the complete text:

```kotlin
import dev.knapshots.testing.snapshot.assertSnapshot
import dev.knapshots.testing.snapshot.textSnapshotting

val greeting = "Hello, Ada!"

assertSnapshot(
  value = greeting,
  expected = "Hello, Ada!",
  using = textSnapshotting,
)
```

If the greeting changes, the assertion fails with the changed lines and their context:

```diff
− expected / + actual
@@ -1,1 +1,1 @@
− Hello, Ada!
+ Hello, Grace!
```

That same comparison works for a generated source file, a diagnostic, or any other text. Trailing whitespace, tabs, carriage returns, and a missing final newline are made visible. Large changes use a bounded comparison and may produce a less compact diff.

This basic `assertSnapshot` compares against the value you provide in memory; it does not create or update a file. Compiler, KSP, and editor assertions build on the same idea and can [record expectations inline](PLUGIN-TESTING.md#output-and-diagnostics).

## Snapshot your own values

A `Snapshotting<Value, Format>` strategy describes how to capture a value and compare its representation. You can adapt an existing text strategy to another type:

```kotlin
data class Report(val title: String, val items: List<String>)

val reportSnapshotting = textSnapshotting.pullback<Report> { report ->
  (listOf(report.title) + report.items).joinToString("\n")
}

val report = Report("Build", listOf("Compiled", "Tested"))

assertSnapshot(
  value = report,
  expected = "Build\nCompiled\nTested",
  using = reportSnapshotting,
)
```

The assertion now compares the same readable representation each time. To define a different comparison, construct a `Diffing<Format>` and use it in a `Snapshotting` strategy. Knapshots currently supplies text comparison; it does not automatically format arbitrary objects or record image snapshots.

Continue with [testing a KSP processor](KSP-TESTING.md) to see how Knapshots records generated source alongside a test.

See the [API reference](api/index.md) for the complete declarations.
