# Test fixtures and coverage

Knapshots includes small compiler plugins and a KSP processor solely for testing its own assertions. Like the example macros in [MacroTesting](https://github.com/pointfreeco/swift-macro-testing), these fixtures produce predictable behavior that tests can observe; they are not dependencies for consumers.

## Compiler plugin

The fixture's `@AddMember` and `@AddProperty` annotations generate members on a class. It also reports source-located errors and warnings, transforms a string in IR, and can write concise FIR and IR observations. Tests use it to exercise compiler diagnostics, generated members, inline recording, bytecode, different declaration shapes, and execution of compiled output.

The embedded and Gradle compiler hosts are tested separately. A lightweight IDE fixture also loads the test plugin to check generated references and editor diagnostics.

## KSP processor

The test processor's `@AddGreeting` annotation generates a Kotlin greeting object. It can report errors and warnings, generate source across rounds, and participate alongside another processor. Tests exercise generated files, diagnostics, multiple sources, separately compiled dependencies, inline recording, and execution of generated code.

## Editor and consumer tests

Lightweight IntelliJ fixtures test editor observations and the current single-file quick-fix support. Imported-project tests exercise IDE launch and project synchronization; the bundled-adapter matrix runs a single release-shaped candidate against selected IDEs. A separate Maven consumer verifies published artifact metadata and the Gradle setup.

The recording tests cover missing, changed, and existing snapshots, nested and multiple assertions, escaped strings, line endings, and atomic failure when an edit cannot be safely applied. These cases draw on the testing approach in [SnapshotTesting](https://github.com/pointfreeco/swift-snapshot-testing) and [MacroTesting](https://github.com/pointfreeco/swift-macro-testing).

## Current boundaries

Same-line compiler diagnostic ranges can be rendered when the compiler supplies an end location. Multiline ranges fall back to a start caret. The embedded compiler host does not model structured diagnostic notes or compiler fix-its, and the Gradle host currently reports failed build output as one diagnostic.

The KSP host captures generated Kotlin and Java source, not resources. The lightweight IDE fixture can snapshot single-file quick fixes at diagnostic locations; imported-project and multi-file quick fixes are not yet supported. Compatibility coverage for a particular IDE or Kotlin version is evidence for that tested combination, not a guarantee for every version.
