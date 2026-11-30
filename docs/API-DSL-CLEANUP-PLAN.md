# Knapshots assertion API and DSL cleanup

Status: in progress. This plan describes the intended design and implementation work; examples are goals unless their implementation is noted below. Knapshots is pre-release, so favor a coherent API over preserving redundant early forms. Inspect real consumers to plan migration, but do not preserve an inconsistent API solely because KPaths currently uses it. KPaths tests and helpers may be changed to fit the cleaned-up API.

## Progress

- Implemented direct diagnostic snapshots and top-level focused diagnostics across compiler, KSP, and editor assertions; default recording emits direct `diagnostics(...)` calls. Common diagnostic grouping lives in the snapshot foundation.
- Removed `sourceDiagnosticsSnapshot`; the distinct advanced raw-text check is named `rawDiagnostics`.
- Added compiler additional-source support to the normal trailing DSL, hardened failed-run checks, and allowed KSP input-only recording alongside an entry point. Migrated representative KPaths tests.
- Removed the KSP expectation parameters for outcome, generated source, and diagnostics; structured checks use the DSL and unparsed output can be checked with `outputContains`. Migrated their KPaths consumers.
- Removed compiler snapshot parameters in favor of the assertion DSL. Multi-module source discovery and same-line recording are covered by tests, and the KPaths compiler contracts use the new API.
- Direct versioned recording now emits `default` / `versioned` blocks, redundant public snapshot overloads are hidden, and compiler/KSP and editor share versioned-snapshot bookkeeping while retaining their own selector rules.
- Legacy snapshot-wrapper and recorder internals, broader documentation work, and full compatibility-matrix verification remain outstanding.

## Goal

Make the everyday experience across `assertCompiler`, `assertKsp`, and `assertEditor` recognizable from Point-Free's MacroTesting: write a small input, run the test, review the recorded output and inline diagnostics, then run again to compare it. Introduce focused checks and version-specific behavior only when a test needs them. See the local MacroTesting sources and its guides when making design decisions; match their philosophy, not Swift-specific syntax or assumptions about what Kotlin can observe.

A test with no expectation block is the starting point:

```kotlin
assertCompiler(source)
assertKsp(source)
assertEditor(source)
```

With recording enabled for missing expectations, the first run writes expectations into the test and fails with a review-and-rerun message. Subsequent runs compare those expectations. Respect explicit recording modes and their existing assertion, scoped, and global precedence. Recording disabled must not silently pass a missing expectation. Recording all should replace an existing selected expectation, while preserving other expectations and nonmatching version branches.

## Public API shape

The examples below are proposed unless explicitly described as current. Use the same verbs and structure across assertions where they represent the same concept, without pretending compiler output, generated source, and editor observations are interchangeable.

```kotlin
assertKsp(source) {
  generated()
  diagnostics()
}
```

Empty output calls request recording; calls containing a string compare that expected snapshot and are replaced when recording requires it:

```kotlin
assertKsp(source) {
  generated("""
    // FILE: kotlin/Greeting.kt
    // Generated source
  """)
  diagnostics("""
    // Input source with inline diagnostics
  """)
}
```

Use the corresponding `fir()`, `ir()`, and `diagnostics()` for the compiler; bytecode remains explicitly requested. Use `diagnostics()` for editor diagnostics. An input-only assertion should automatically record its complete *defined default* without requiring any of these calls. The recorded representation can be a trailing block: the simple input-only call is the starting state, not the permanent form after recording.

Allow focused diagnostics either at the assertion level or grouped, with equivalent behavior:

```kotlin
assertKsp(source) {
  generated()
  error("Unsupported declaration", line = 1)
  warning("Consider a different name", line = 2)
}

assertKsp(source) {
  diagnostics {
    error("Unsupported declaration", line = 1)
    warning("Consider a different name", line = 2)
  }
}
```

Individual expectations in both locations accumulate. Reject a complete diagnostic snapshot combined with individual diagnostic expectations unless a deliberate, documented composition rule is designed and tested. Avoid exposing fix-it assertions before the relevant host actually supports them; editor quick-fix behavior and compiler diagnostic fix-its are distinct capabilities.

Retain `succeeds()` and `fails()` for explicit outcome-only or targeted checks. A user who intentionally checks an expected failure must be able to do so without being forced to specify every diagnostic. Document the difference between an outcome-only check, targeted diagnostics, and a complete snapshot, including how each treats unexpected errors.

Preserve version-specific snapshots, with the same structural API for applicable captures:

```kotlin
assertCompiler(source) {
  diagnostics {
    default()
    versioned("2.5.*")
  }
}
```

Record only the matching branch, leave unmatched empty branches untouched, and select the most specific applicable selector. Preserve existing top-level `default { ... }` and `versioned(...) { ... }` behavior and resolve expectations per capture: direct capture blocks are equivalent to the corresponding top-level default capture; a top-level default can cover other captures, and conflicts on the same capture are diagnosed. Maintain distinct Kotlin-version and IDE-version selector semantics, including preview ordering and IDE release families; do not assume their selector languages are identical. Test existing nested and top-level rules before changing them.

## Define the observable default output

- **Compiler:** inline diagnostics plus FIR and IR that the configured compiler host can provide. Bytecode is opt-in. A generic Kotlin compiler plugin does not automatically provide an expansion or FIR/IR dump; decide explicitly whether a host without either capture should fail with an actionable message or allow a clearly identified diagnostics-only default. Do not advertise an unavailable compiler expansion.
- **KSP:** supported generated Kotlin/Java files, their paths, and inline diagnostics. Generated resources are currently outside this default; document that boundary and consider resource capture separately.
- **Editor:** inline diagnostics for the supplied source files. Reference resolution, completions, and quick fixes are additional observations requested explicitly; there is no bounded automatic snapshot of every possible editor action.

An output snapshot is complete only relative to the named, supported observations above. Specify how multiple input files, warnings, notes, incomplete compiler captures, and failed runs render. Snapshotting an expected error must be possible without adding `fails()`. Decide and test how a change in compilation outcome is detected even when diagnostics are absent or incomplete; do not accidentally conflate a successful run with a failed one.

## Correctness first

1. Add regression tests for the two verified false-positive scenarios: a legacy focused compiler capture matching despite a failed compilation with an error, and a KSP `mainClass` request passing when compilation fails before execution. Enforce the chosen outcome/diagnostic policy without breaking intentional `fails()` tests.
2. Check equivalent focused paths in all assertions, including generated-only or FIR-only expectations, missing captures, unexpected errors, missing snapshots with recording off, and a host that returns failure without structured errors. Spell out which checks are strict and which are deliberately focused.
3. Ensure execution requests fail meaningfully when compilation fails or the entry point did not run, unless the test explicitly expects the relevant failure.

## Consolidate the DSL and implementation

1. Inventory existing public overloads and their uses in Knapshots, its fixture projects, KPaths, the guides, and API reference. Classify each as canonical user API, advanced integration API, redundant, or internal implementation detail. In particular review KSP's parallel generated/diagnostic/outcome parameters, compiler `SnapshotExpectation` and direct phase arguments, editor `diagnosticsSnapshot` / `sourceDiagnosticsSnapshot`, and low-level compiler snapshot helpers. Remove or relocate redundant forms only after checking consumers; record any necessary migration.
2. Add direct `diagnostics(expected: String)` overloads and top-level `error` / `warning` where supported, delegating to one diagnostic expectation model. Preserve a structured diagnostics block for focused and versioned checks. Prevent ambiguous overload resolution and provide useful errors for conflicting expectations.
3. Extract genuinely shared pieces into an appropriate dependency-light foundation, building on `knapshots-snapshots`: snapshot expectation state, missing/default/versioned selection, recording decisions, normalized source locations, and common diagnostic matching/rendering where semantics agree. Introduce thin adapters for compiler, KSP, and editor differences. Keep public APIs idiomatic and avoid forcing consumers of one assertion to depend on an unrelated host.
4. Unify source-file descriptions where practical, including a straightforward way to use additional sources with the default configured compiler host and the DSL. Keep source filenames and host-specific configuration available when genuinely needed; do not require scaffolding for a single input.
5. Consolidate inline recording and source rewriting where safe. A single recording request should support multiple updates without overwrites, preserve comments/formatting and unmatched version branches, and fail clearly when a source location or safe rewrite cannot be determined. Preserve the isolated worker where needed for classpath separation; sharing code does not mean merging incompatible JVM environments.
6. Keep shared implementation out of the everyday API. Avoid inventing a new generic framework where a small common model or internal function is enough. Keep domain-specific host adapters and IDE lifecycle code in their respective modules.

## Tests and verification

- Add common contract tests for compiler, KSP, and editor: missing recording, review failure, replay, changed output, record all/none, source diagnostics, empty output, expected errors, and scoped/per-assertion recording precedence.
- Exercise generated output and diagnostics together; focused checks; top-level and grouped diagnostic accumulation; invalid snapshot/individual combinations; and clear failures for missing captures or unexpected outcomes.
- Test inline rewriting with multiple calls and updates in one file, comments, multiline strings, imports, indentation, locations, nonmatching version branches, and changed files. Include tests for default and versioned recording and the existing top-level/nested resolution semantics.
- Test version selector boundaries and precedence for both compiler and IDE domains, including preview releases and release-family specificity. Run representative tests against more than one Kotlin version and IDE build when practical; unit tests of selector functions alone do not prove end-to-end recording.
- Use the test compiler plugin and KSP processor to exercise real compiler and generator paths; use a realistic editor fixture for host behavior. Fake hosts are useful for exhaustive edge cases but are not a replacement for integration tests.
- Migrate KPaths locally as a consumer and verify its meaningful compiler, KSP, and editor tests. Keep KPaths-specific compatibility and integration tests in KPaths rather than moving all helpers into Knapshots.
- Run appropriate local unit and integration checks first. Run existing compatibility/IDE CI matrices when the implementation and local verification justify the longer jobs, rather than for each small edit.

## Documentation and completion

Rewrite the compiler, KSP, and editor articles around the smallest useful input, the actual recorded assertion, a rerun, and a meaningful diff. Then progressively introduce focused assertions, versioning, multiple sources, integrations, and capture limitations. Keep examples free of repetitive annotation/package scaffolding when the project setup already supplies it. Update the README, installation/Gradle guide, recording guide, API reference, and KPaths examples to use the same terminology and canonical forms. Explain required test-classpath imports and host setup once, near setup, rather than repeating boilerplate in every example.

Done means: all three defaults have documented and tested observable contracts; recording and focused DSLs are consistent where applicable; unsupported capture is never implied; no verified false-positive remains; duplicate public forms are removed or clearly justified; shared implementation has one source of truth where behavior is shared; real consumer tests pass; and the guides show the preferred experience first.

## Explicit cleanup inventory

These are proposed dispositions based on the current source and call sites, not changes already made. Migrate KPaths and Knapshots tests and helpers as part of this work; current KPaths call sites are not a backward-compatibility constraint. Preserve independently useful capabilities only where they fit the intended library design, with a cleaner equivalent where appropriate.

### Replace duplicate everyday assertion forms

| Current API or behavior | Disposition | Replacement or migration |
| --- | --- | --- |
| KSP `assertKsp(..., generated = ..., succeeds = ..., diagnostics = ..., expectedDiagnostics = ..., diagnosticSnapshot = ...)` | **Remove the duplicate expectation parameters** after migration. They compete with the trailing DSL and make the main function hard to scan. | Use `generated(...)`, `succeeds()` / `fails()`, `diagnostics(...)`, and top-level or grouped `error(...)` / `warning(...)`. The old `diagnostics: List<String>` performs substring checks against raw process output; determine whether any consumer needs that separate capability before removing it, rather than silently treating it as a structured diagnostic. |
| Compiler `assertCompiler(..., fir = ..., ir = ..., bytecode = ..., diagnostics = ...)` overloads using `SnapshotExpectation` | **Replace the parameter-based snapshot surface** with the shared trailing DSL. | Use `fir(...)`, `ir(...)`, `bytecode(...)`, and `diagnostics(...)`; use `default` / `versioned` blocks for alternatives. Keep source files and host injection available through a coherent advanced interface. KPaths' `FutureCompilerPluginContractTest` and Knapshots fixture tests currently use this style and must be migrated. |
| `SnapshotExpectation(default, versions, missing)` and standalone `snapshot()` in assertion APIs | **Stop requiring these public wrappers in ordinary tests**; make internal or relocate to an advanced API if a verified integration needs them. | Empty calls such as `fir()`, `generated()`, and `diagnostics()` request recording; string arguments assert snapshots; versioned blocks choose alternatives. Migrate existing tests of the map representation to the selector/recording contracts before removing it. |
| `diagnostics { snapshot(...) }` for a full snapshot | **Stop generating and documenting this nested spelling as the standard.** | Record `diagnostics()` directly to `diagnostics("""...""")`. Keep `diagnostics { ... }` for grouped individual checks and versioned alternatives. Decide whether the nested `snapshot(...)` form can be removed once old recorded tests are migrated. |
| Editor `sourceDiagnosticsSnapshot(...)` | **Replace the old named form.** | Use the canonical source-context `diagnostics(...)`, including recording. Update its tests and source-rewriter fixtures. |
| Editor `diagnosticsSnapshot(...)` | **Remove or relocate the old spelling, but do not silently change its behavior.** | It currently compares raw diagnostic text, whereas `sourceDiagnosticsSnapshot` includes source context; the two formats are not equivalent. Migrate the actual KPaths editor fixture use and decide whether raw text still warrants a clearly named advanced assertion or can be represented by focused diagnostic checks. |
| `assertCompilerSnapshots(...)` and `assertCompilerSnapshotFiles(...)` | **Move out of the primary assertion story; evaluate each for a supported advanced boundary.** | Inline compiler tests should use `assertCompiler`. KPaths' `CompilerContractAssertions.kt` currently uses the file-backed helper. Migrate or rewrite that test if the inline API better serves it; preserve a file-backed workflow only if its capability has independent value. File-backed snapshots are an advanced option, not a default. |
| `recordVersion` and `SnapshotExpectation.versions` | **Replace the implicit map-based version-recording route where possible.** | Explicit `default()` / `versioned(selector)` branches make the intended target visible. Audit existing semantics and users first; do not remove a capability to record a new version branch without a tested equivalent. |
| Public recorder/source-location plumbing (`InlineSnapshotLocation`, `EditorSnapshotLocation`, recording workers and helpers) in normal examples | **Remove from the introductory surface, not automatically from the library.** | Discover test locations by default. Retain an explicit advanced/integration escape hatch if its tests and real uses require it; avoid leaking worker mechanics into ordinary test signatures where possible. |

### Fix confusing or unsafe behavior

- `assertCompiler` can compare an older focused phase snapshot and pass despite a failed compilation and an error. Fix the verified false-positive and the misleading KDoc that says this overload compiles a successful snippet. Establish an explicit policy for focused checks and intentionally failing tests.
- `assertKsp(..., mainClass = ...)` can pass after compilation failed before the requested program ran. A requested execution must not be reported as checked when it did not run; preserve explicit tests of failure.
- The presence of `mainClass` currently changes whether KSP treats an otherwise expectation-free assertion as input-only. Separate execution configuration from the choice to snapshot, and specify how execution results relate to default and focused checks.
- A compiler host can advertise no FIR/IR and the default may capture diagnostics alone. Do not imply that all compiler output was captured. Make the supported-capture contract and behavior for a host with no phase captures explicit and actionable.
- Do not make an empty trailing block, a narrow expectation, and a genuinely input-only assertion accidentally behave as if they captured the same things. Define and test their behavior, including `assertCompiler(source) { succeeds() }` and other outcome-only checks.
- Do not silently ignore unexpected errors just because one output was selected, while still allowing intentional outcome-only `fails()` and explicitly expected diagnostics. Define exact strictness for snapshot versus focused assertions and apply it consistently.
- Remove stale code comments and guides that promise a different recording mode, output, success requirement, or IDE capability than the implementation provides. Do not describe KSP resource capture, compiler fix-its, or automatic editor-reference enumeration as implemented.

### Consolidate duplicated infrastructure without flattening host differences

- The compiler and KSP currently expose `CompilerSource` and `KspSource`, while the editor has `EditorSource`, all representing a filename and text. Investigate a common public source-file value or small adapters, and ensure configured-host compiler assertions accept additional sources with the normal DSL. Keep module dependencies light.
- The compiler and editor have separate versioned snapshot builders and separate location types; KSP reuses compiler snapshot types. Extract common selection, recording, source-location, and expectation machinery where the semantics really match. Keep Kotlin versus IDE selector resolution and host-specific diagnostic metadata distinct.
- The editor's raw-observations `assertEditor(...)`, explicit hosts, compiler host/provider, and KSP host/provider are legitimate integration seams. Clearly label them advanced; do not remove them just because the default interface is simpler.
- Keep the independent `assertSnapshot` facility and bytecode capture: neither is a redundant spelling of the three main assertions. Bytecode stays opt-in.

### Verify the transition

For every removed spelling, migrate Knapshots' own tests and the KPaths consumer to the new design, rewriting test intent where appropriate. Verify that valuable coverage is retained—especially around raw versus source-context diagnostics, file-backed versus inline snapshots, targeted diagnostics, version selection, and recording—without requiring the old API shapes or every legacy behavior to survive. Delete obsolete overloads, old rewrite patterns, and tests tied only to old syntax after the replacement is covered. Update the generated API reference as well as narrative guides so old forms do not remain discoverable as preferred APIs.
