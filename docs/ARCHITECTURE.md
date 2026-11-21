# Architecture

Knapshots separates snapshot comparison, assertions, and the tools that run source. A project can use a text snapshot without loading a compiler or an IDE; compiler, KSP, and editor assertions build on the same comparison and recording concepts.

## Modules

| Module | Responsibility |
| --- | --- |
| `knapshots-snapshots` | Snapshot strategies, comparisons, text diffs, and shared recording scopes. |
| `knapshots-junit` | The `@RecordSnapshots` JUnit annotation and scoped test integration. |
| `knapshots-compiler` | Compiler assertions, inline recording, and the embedded JVM compiler host. |
| `knapshots-compiler-gradle` | A compiler host backed by a temporary Gradle project. |
| `knapshots-ksp` | KSP assertions and their temporary-project host. |
| `knapshots-bytecode` | JVM bytecode inspection and optional snapshots. |
| `knapshots-editor` | Editor requests, observations, assertions, and recording policy. |
| `knapshots-editor-junit` | JUnit integration for selecting an editor host. |
| `knapshots-ide-runner` | Imported-project materialization, IDE launch, and the bundled adapter. |
| `knapshots-compatibility` | Kotlin and Android Studio version resolution and compatibility reports. |
| `knapshots-gradle-plugin` | Project configuration, test dependency selection, and compatibility tasks. |

The Gradle plugin's default dependency selection covers snapshots, compiler assertions, and KSP assertions. Editor testing is enabled separately. See [Getting started](GETTING-STARTED.md) for the consumer setup.

## How editor assertions run

The JUnit test calls `assertEditor` with source and expectations. The runner creates a temporary Gradle project and starts the selected IDE in an isolated sandbox with the Knapshots adapter. The adapter observes diagnostics and requested references, then returns those observations to the test process for comparison.

The IDE integration for the compiler plugin under test is separate from the Knapshots adapter. For a KEFS-based plugin, the test project also needs KEFS and a compatible IDE compiler-plugin artifact. The [compatibility guide](COMPATIBILITY.md#how-kefs-selects-the-ide-plugin) explains how those pieces fit together.

A release-shaped runner with the adapter bundled has been exercised locally and on CI. Publishing the first release and making the bundle a required part of the release build are still pending. The lightweight IntelliJ fixture is a separate optional build against a selected IDE; it does not replace an imported-project test.

## How recording works

Compiler, KSP, and editor assertions compare recorded expectations with new observations. When recording is enabled, Knapshots rewrites the appropriate expectation in the test source and fails the test so that the change can be reviewed. Batches of inline updates are applied atomically.

An editor assertion runs the rewrite in an isolated worker: the IDE test process does not need to share the recorder's Kotlin compiler classpath. [Recording in a test or suite](PLUGIN-TESTING.md#recording-in-a-test-or-suite) describes the recording modes and scope precedence.

## Testing Knapshots

Small test-only compiler and KSP plugins exercise the actual compiler and processor boundaries. The [test fixtures guide](TEST-FIXTURES.md) describes their purpose and the main checks. Separate consumer tests resolve release-shaped Maven artifacts, and IDE compatibility tests exercise a bundled candidate against selected IDE builds.
