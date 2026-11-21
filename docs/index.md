# Knapshots

Test the code your Kotlin tools produce—and what developers see when they use those tools.

Suppose a processor generates a greeting for an annotated class. Start a test with the source it should process:

```kotlin
@Test fun `generates a greeting`() {
  assertKsp("""
    @AddGreeting class Example
  """)
}
```

Run the test and Knapshots records the generated source and diagnostics alongside it. Review the result, then run the test again. If a later change alters the generated code, the test shows a focused difference. You can check a whole output without writing a separate assertion for each declaration.

The same idea scales from a [simple text comparison](SNAPSHOTS.md) to [compiler diagnostics](COMPILER.md), [KSP-generated files](KSP-TESTING.md), and even [what an actual IDE resolves and highlights](EDITOR.md). Start with the behavior you want to observe; add more detail when the test needs it.

## Explore

- **[Get started](GETTING-STARTED.md):** add Knapshots and write your first test.
- **[Snapshot values](SNAPSHOTS.md):** compare text and adapt a strategy to your own types.
- **[Test compiler plugins](COMPILER.md):** check compilation, diagnostics, and available compiler output.
- **[Test KSP processors](KSP-TESTING.md):** record generated source and diagnostics, and run generated code.
- **[Test editor behavior](EDITOR.md):** check references and diagnostics in an IDE.
- **[Test compatibility](COMPATIBILITY.md):** run your checks against selected Kotlin and IDE versions.

Knapshots is inspired by Point-Free's [SnapshotTesting](https://github.com/pointfreeco/swift-snapshot-testing) and [MacroTesting](https://github.com/pointfreeco/swift-macro-testing). Their approach to expressive, reviewable tests shaped this library.
