package dev.knapshots.testing.compiler

import dev.knapshots.testing.snapshot.trimSnapshotIndent
import dev.knapshots.testing.snapshot.compareSnapshot
import dev.knapshots.testing.snapshot.textSnapshotting

/** A named Kotlin source file supplied to a compiler integration. */
public data class CompilerSource(
  val fileName: String,
  val text: String,
)

/** A compiler invocation assembled from an assertion's expectations. */
public data class CompilerRequest(
  val sources: List<CompilerSource>,
  val compilerVersion: String,
  val captures: Set<CompilerSnapshotKind>,
)

/** A compiler diagnostic captured by an integration. */
public data class CompilerDiagnostic(
  val severity: CompilerDiagnosticSeverity,
  val message: String,
  val location: String? = null,
  /** One-based column when supplied by the compiler. */
  val column: Int? = null,
  /** One-based, exclusive end position when the compiler supplies a range. */
  val endLine: Int? = null,
  val endColumn: Int? = null,
)

public enum class CompilerDiagnosticSeverity { ERROR, WARNING, INFO }

/** The result of one compiler invocation, including only the captures that were available. */
public data class CompilerResult(
  val succeeded: Boolean,
  val diagnostics: List<CompilerDiagnostic> = emptyList(),
  val captures: Map<CompilerSnapshotKind, String> = emptyMap(),
  /** Compiled JVM class files keyed by their relative resource paths. */
  val classFiles: Map<String, ByteArray> = emptyMap(),
) {
  /** Loads compiled classes and exposes their bytecode as classpath resources. */
  public fun classLoader(parent: ClassLoader = Thread.currentThread().contextClassLoader): ClassLoader {
    val files = classFiles.mapValues { it.value.copyOf() }
    return object : ClassLoader(parent) {
      override fun findClass(name: String): Class<*> {
        val bytes = files[name.replace('.', '/') + ".class"] ?: throw ClassNotFoundException(name)
        return defineClass(name, bytes, 0, bytes.size)
      }
      override fun getResourceAsStream(name: String): java.io.InputStream? =
        files[name]?.inputStream() ?: super.getResourceAsStream(name)
    }
  }
}

/** Implemented by a compiler backend; Knapshots does not prescribe a compiler API. */
public fun interface CompilerHost {
  public fun compile(request: CompilerRequest): CompilerResult
  /** FIR and IR captures available to an input-only assertion without additional configuration. */
  public fun defaultSnapshotKinds(): Set<CompilerSnapshotKind> = emptySet()
}

/** Set the FIR and IR captures an input-only assertion should request from this host. */
public fun CompilerHost.withDefaultSnapshotKinds(kinds: Set<CompilerSnapshotKind>): CompilerHost {
  val underlying = this
  val defaults = kinds.toSet()
  require(defaults.all { it == CompilerSnapshotKind.FIR || it == CompilerSnapshotKind.IR }) {
    "Only FIR and IR can be default captures; request bytecode or custom captures explicitly."
  }
  return object : CompilerHost {
    override fun defaultSnapshotKinds(): Set<CompilerSnapshotKind> = defaults
    override fun compile(request: CompilerRequest): CompilerResult = underlying.compile(request)
  }
}

/**
 * Compiles one source file and checks its result.
 *
 * Compilation outcome checks are optional; specify succeeds() or fails() for an outcome-only check.
 */
public fun assertCompiler(
  source: String,
  compilerVersion: String,
  compiler: CompilerHost,
  fileName: String = "Main.kt",
  record: SnapshotRecording = configuredRecording(),
  recordVersion: Boolean = configuredRecordVersion(),
  location: InlineSnapshotLocation? = null,
  additionalSources: List<CompilerSource> = emptyList(),
  block: CompilerExpectations.() -> Unit = {},
) {
  assertCompiler(
    sources = listOf(CompilerSource(fileName, source)) + additionalSources,
    compilerVersion = compilerVersion,
    compiler = compiler,
    record = record,
    recordVersion = recordVersion,
    location = location,
    block = block,
  )
}

/** Compiles multiple source files and checks one unified compiler result. */
public fun assertCompiler(
  sources: List<CompilerSource>,
  compilerVersion: String,
  compiler: CompilerHost,
  record: SnapshotRecording = configuredRecording(),
  recordVersion: Boolean = configuredRecordVersion(),
  location: InlineSnapshotLocation? = null,
  block: CompilerExpectations.() -> Unit,
) {
  require(sources.isNotEmpty()) { "At least one compiler source is required." }
  require(sources.map { it.fileName }.distinct().size == sources.size) { "Source file names must be unique." }
  require(compilerVersion.isNotBlank()) { "A compiler version is required." }
  sources.forEach { source ->
    require(source.fileName.isNotBlank()) { "A compiler source file name must not be blank." }
  }

  val expectations = CompilerExpectations(record, recordVersion, compilerVersion).apply(block).resolveVersions().prepareRecordingTargets()
  val autoTarget = if (record != SnapshotRecording.NONE && expectations.shouldAutomaticallyCaptureDiagnostics()) location ?: discoverInlineSnapshotLocation() else null
  val autoOriginal = autoTarget?.let { java.nio.file.Files.readString(it.file) }
  val autoKinds = if (autoTarget != null) compiler.defaultSnapshotKinds().intersect(setOf(CompilerSnapshotKind.FIR, CompilerSnapshotKind.IR)) else emptySet()
  val result = compiler.compile(
    CompilerRequest(
      sources = sources.map { source -> source.copy(text = source.text.trimIndent()) },
      compilerVersion = compilerVersion,
      captures = expectations.snapshotKinds() + autoKinds,
    ),
  )
  expectations.verify(result, compilerVersion, sources.map { it.copy(text = it.text.trimIndent()) }, autoTarget, autoOriginal, autoKinds)
}

/** Configures the result expected from [assertCompiler]. */
public class CompilerExpectations internal constructor(
  private val recording: SnapshotRecording = SnapshotRecording.NONE,
  private val recordVersion: Boolean = false,
  private val compilerVersion: String = org.jetbrains.kotlin.config.KotlinCompilerVersion.VERSION,
) {
  private val versionBranches = linkedMapOf<String, CompilerExpectations.() -> Unit>()
  private var defaultBranch = false
  private var isBranch = false
  private var expectedSuccess: Boolean? = null
  private val expectedDiagnostics = mutableListOf<ExpectedCompilerDiagnostic>()
  private var hasDiagnosticSnapshot = false
  private var hasDiagnosticBlock = false
  private val diagnosticGrouping = dev.knapshots.testing.snapshot.internal.DiagnosticGrouping()
  private var diagnosticSnapshot: SnapshotExpectation? = null
  private var diagnosticLocation: InlineSnapshotLocation? = null
  private var diagnosticCall: String = "snapshot"
  private var originalTestSource: String? = null
  private val expectedSnapshots = linkedMapOf<CompilerSnapshotKind, SnapshotExpectation>()
  private data class PhaseUpdate(val call: String, val target: () -> Pair<InlineSnapshotLocation, String>)
  private val phaseUpdates = mutableMapOf<CompilerSnapshotKind, PhaseUpdate>()
  private val versionedPhaseKinds = mutableSetOf<CompilerSnapshotKind>()
  private var diagnosticTarget: (() -> Pair<InlineSnapshotLocation, String>)? = null

  /** Groups default expectations; equivalent to declaring them at the assertion level. */
  public fun default(block: CompilerExpectations.() -> Unit) {
    check(!isBranch && !defaultBranch) { "Only one default block is allowed." }
    defaultBranch = true
    block()
  }

  /** Overrides individual expectations for matching compiler versions. */
  public fun versioned(selector: String, block: CompilerExpectations.() -> Unit) {
    check(!isBranch) { "Version blocks cannot be nested." }
    check(selector !in versionBranches) { "Duplicate version selector: $selector." }
    versionBranches[selector] = block
  }

  internal fun resolveVersions(): CompilerExpectations {
    if (versionBranches.isEmpty()) return this
    val selected = selectCompilerVersion(versionBranches.keys, compilerVersion) ?: return this
    val branch = CompilerExpectations(recording, recordVersion, compilerVersion).also { it.isBranch = true }.apply(versionBranches.getValue(selected))
    branch.expectedSuccess?.let { expectedSuccess = it }
    branch.expectedSnapshots.forEach { (kind, snapshot) ->
      expectedSnapshots[kind] = snapshot
      phaseUpdates.remove(kind)
      versionedPhaseKinds.remove(kind)
      if (kind in branch.versionedPhaseKinds) versionedPhaseKinds.add(kind)
      branch.phaseUpdates[kind]?.let { phaseUpdates[kind] = it }
    }
    if (branch.hasDiagnosticBlock) {
      hasDiagnosticBlock = true
      hasDiagnosticSnapshot = branch.hasDiagnosticSnapshot
      diagnosticSnapshot = branch.diagnosticSnapshot
      diagnosticLocation = branch.diagnosticLocation
      diagnosticTarget = branch.diagnosticTarget
      diagnosticCall = branch.diagnosticCall
      originalTestSource = branch.originalTestSource
      expectedDiagnostics.clear()
      expectedDiagnostics.addAll(branch.expectedDiagnostics)
    }
    return this
  }

  internal fun prepareRecordingTargets(): CompilerExpectations {
    phaseUpdates.replaceAll { _, pending ->
      val captured = pending.target()
      PhaseUpdate(pending.call) { captured }
    }
    diagnosticTarget = diagnosticTarget?.let { pending ->
      val captured = pending()
      val prepared: () -> Pair<InlineSnapshotLocation, String> = { captured }
      prepared
    }
    return this
  }

  private fun versionedPhase(kind: CompilerSnapshotKind, block: VersionedSnapshotExpectations.() -> Unit) {
    val entry = VersionedSnapshotExpectations().apply(block).selected(compilerVersion)
    val expected = entry.expected?.let(::SnapshotExpectation) ?: dev.knapshots.testing.compiler.snapshot()
    check(expectedSnapshots.put(kind, expected) == null) { "A ${kind.name} compiler snapshot was already requested." }
    versionedPhaseKinds.add(kind)
    if (dev.knapshots.testing.snapshot.mayRecordSnapshot(recording, expected.missing, false)) {
      phaseUpdates[kind] = PhaseUpdate(entry.call) {
        val target = entry.recordingLocation()
        target to java.nio.file.Files.readString(target.file)
      }
    }
  }

  /** Expects the compiler to complete successfully. */
  public fun succeeds() {
    expectSuccess(true)
  }

  /** Expects compilation to fail. */
  public fun fails() {
    expectSuccess(false)
  }

  /** Record a diagnostic snapshot, expanding to a diagnostics block. */
  public fun diagnostics(location: InlineSnapshotLocation? = null) {
    diagnostics { snapshot(location = location) }
    diagnosticCall = "diagnostics"
  }

  /** Compare or record diagnostics rendered inline with the source. */
  public fun diagnostics(expected: String, location: InlineSnapshotLocation? = null) {
    diagnostics { snapshot(expected, location) }
    diagnosticCall = "diagnostics"
  }

  public fun error(messageContains: String, location: String? = null, line: Int? = null, file: String? = null, column: Int? = null) {
    diagnosticGrouping.individual { diagnostics { error(messageContains, location, line, file, column) } }
  }

  public fun warning(messageContains: String, location: String? = null, line: Int? = null, file: String? = null, column: Int? = null) {
    diagnosticGrouping.individual { diagnostics { warning(messageContains, location, line, file, column) } }
  }

  /** Checks individual diagnostics. Unmatched error diagnostics fail by default. */
  public fun diagnostics(block: CompilerDiagnosticExpectations.() -> Unit) {
    diagnosticGrouping.begin(hasDiagnosticBlock, hasDiagnosticSnapshot, expectedDiagnostics.isNotEmpty())
    hasDiagnosticBlock = true
    CompilerDiagnosticExpectations(expectedDiagnostics, compilerVersion, { expected, location ->
      check(!hasDiagnosticSnapshot && expectedDiagnostics.isEmpty()) { "Diagnostic snapshots and individual expectations cannot be combined." }
      hasDiagnosticSnapshot = true
      diagnosticSnapshot = expected
      if (dev.knapshots.testing.snapshot.mayRecordSnapshot(recording, expected == null || expected.missing, recordVersion)) {
        val frames = Throwable().stackTrace
        diagnosticTarget = {
          val target = location ?: discoverInlineSnapshotLocation(frames)
          target to java.nio.file.Files.readString(target.file)
        }
      }
    }, { entry ->
      check(!hasDiagnosticSnapshot && expectedDiagnostics.isEmpty()) { "Diagnostic snapshots and individual expectations cannot be combined." }
      hasDiagnosticSnapshot = true
      diagnosticSnapshot = entry.expected?.let(::SnapshotExpectation)
      diagnosticCall = entry.call
      if (dev.knapshots.testing.snapshot.mayRecordSnapshot(recording, entry.expected == null, false)) {
        diagnosticTarget = {
          val target = entry.recordingLocation()
          target to java.nio.file.Files.readString(target.file)
        }
      }
    }).apply(block).finish()
    check(!hasDiagnosticSnapshot || expectedDiagnostics.isEmpty()) { "Diagnostic snapshots and individual expectations cannot be combined." }
  }

  private fun phase(kind: CompilerSnapshotKind, expected: SnapshotExpectation, call: String, location: InlineSnapshotLocation?) {
    check(expectedSnapshots.put(kind, expected) == null) { "A ${kind.name} compiler snapshot was already requested." }
    if (dev.knapshots.testing.snapshot.mayRecordSnapshot(recording, expected.missing, recordVersion)) {
      val frames = Throwable().stackTrace
      phaseUpdates[kind] = PhaseUpdate(call) {
        val target = location ?: discoverInlineSnapshotLocation(frames)
        target to java.nio.file.Files.readString(target.file)
      }
    }
  }

  /** Expects one named compiler capture, with optional compiler-version-specific output. */
  internal fun snapshot(kind: CompilerSnapshotKind, expected: SnapshotExpectation, location: InlineSnapshotLocation? = null) = phase(kind, expected, "snapshot", location)
  public fun snapshot(kind: CompilerSnapshotKind, expected: String, location: InlineSnapshotLocation? = null) = phase(kind, SnapshotExpectation(expected), "snapshot", location)

  /** Compare or record a FIR capture. */
  public fun fir(expected: String? = null, location: InlineSnapshotLocation? = null) = phase(CompilerSnapshotKind.FIR, expected?.let(::SnapshotExpectation) ?: dev.knapshots.testing.compiler.snapshot(), "fir", location)
  internal fun fir(expected: SnapshotExpectation, location: InlineSnapshotLocation? = null) = phase(CompilerSnapshotKind.FIR, expected, "fir", location)
  public fun fir(block: VersionedSnapshotExpectations.() -> Unit) = versionedPhase(CompilerSnapshotKind.FIR, block)

  /** Compare or record an IR capture. */
  public fun ir(expected: String? = null, location: InlineSnapshotLocation? = null) = phase(CompilerSnapshotKind.IR, expected?.let(::SnapshotExpectation) ?: dev.knapshots.testing.compiler.snapshot(), "ir", location)
  internal fun ir(expected: SnapshotExpectation, location: InlineSnapshotLocation? = null) = phase(CompilerSnapshotKind.IR, expected, "ir", location)
  public fun ir(block: VersionedSnapshotExpectations.() -> Unit) = versionedPhase(CompilerSnapshotKind.IR, block)

  /** Compare or record a JVM bytecode capture supplied by the compiler host. */
  public fun bytecode(expected: String? = null, location: InlineSnapshotLocation? = null) = phase(CompilerSnapshotKind.BYTECODE, expected?.let(::SnapshotExpectation) ?: dev.knapshots.testing.compiler.snapshot(), "bytecode", location)
  internal fun bytecode(expected: SnapshotExpectation, location: InlineSnapshotLocation? = null) = phase(CompilerSnapshotKind.BYTECODE, expected, "bytecode", location)
  public fun bytecode(block: VersionedSnapshotExpectations.() -> Unit) = versionedPhase(CompilerSnapshotKind.BYTECODE, block)

  internal fun snapshotKinds(): Set<CompilerSnapshotKind> = expectedSnapshots.keys
  internal fun shouldAutomaticallyCaptureDiagnostics(): Boolean = expectedSuccess == null && !hasDiagnosticBlock && expectedSnapshots.isEmpty()

  internal fun verify(result: CompilerResult, compilerVersion: String, sources: List<CompilerSource>, autoTarget: InlineSnapshotLocation? = null, autoOriginal: String? = null, autoKinds: Set<CompilerSnapshotKind> = emptySet()) {
    val failures = mutableListOf<String>()
    when (expectedSuccess) {
      true -> if (!result.succeeded) failures += "Expected compilation to succeed, but it failed."
      false -> if (result.succeeded) failures += "Expected compilation to fail, but it succeeded."
      null -> Unit
    }
    val inputOnly = shouldAutomaticallyCaptureDiagnostics()
    if (!result.succeeded && expectedSuccess == null && !inputOnly && !hasDiagnosticBlock) {
      failures += "Compilation failed without an expected failure or diagnostic assertion."
    }
    if (!result.succeeded && expectedSuccess == null && (inputOnly || hasDiagnosticSnapshot) &&
      result.diagnostics.none { it.severity == CompilerDiagnosticSeverity.ERROR }) {
      failures += "Compilation failed without a captured error diagnostic; assert the failure explicitly."
    }
    if (!result.succeeded && expectedSuccess == null && hasDiagnosticBlock && !hasDiagnosticSnapshot &&
      expectedDiagnostics.none { it.severity == CompilerDiagnosticSeverity.ERROR }) {
      failures += "Compilation failed without an expected error diagnostic; assert the failure explicitly."
    }
    val autoDiagnostics = inputOnly && recording != SnapshotRecording.NONE
    if (inputOnly && recording == SnapshotRecording.NONE) failures += "Missing diagnostic snapshot; enable recording to insert it."
    if (!hasDiagnosticSnapshot && (hasDiagnosticBlock || expectedSuccess == true || (inputOnly && !autoDiagnostics))) verifyDiagnostics(result.diagnostics, failures, sources.first().fileName)
    val updates = mutableListOf<InlineSnapshotUpdate>()
    expectedSnapshots.forEach { (kind, expected) ->
      val actual = result.captures[kind]
      if (actual == null) {
        failures += "The compiler did not provide the requested ${kind.name} snapshot."
      } else if (shouldRecordSnapshot(expected, actual, compilerVersion, recording, if (kind in versionedPhaseKinds) false else recordVersion)) {
        val pending = checkNotNull(phaseUpdates[kind])
        val (target, original) = pending.target()
        updates += InlineSnapshotUpdate(target, pending.call, mapOf("expected" to actual), original)
      } else if (expected.missing) {
        failures += "Missing ${kind.name} snapshot; enable recording to insert it."
      } else {
        val difference = compareSnapshot(actual.trimEnd('\n', '\r'), trimSnapshotIndent(expected.forVersion(compilerVersion)).trimEnd('\n', '\r'), textSnapshotting)
        if (difference != null) failures += "${kind.name} snapshot for Kotlin $compilerVersion differs:\n${difference.message}"
      }
    }
    if (hasDiagnosticSnapshot) {
      val actual = renderCompilerDiagnostics(sources, result.diagnostics)
      val expectation = diagnosticSnapshot ?: dev.knapshots.testing.compiler.snapshot()
      if (shouldRecordSnapshot(expectation, actual, compilerVersion, recording, if (diagnosticCall in setOf("default", "versioned")) false else recordVersion)) {
        val (target, original) = checkNotNull(diagnosticTarget).invoke()
        diagnosticLocation = target
        originalTestSource = original
        updates += InlineSnapshotUpdate(target, diagnosticCall, mapOf("expected" to actual), original)
      } else if (expectation.missing) {
        failures += "Missing diagnostic snapshot; enable recording to insert it."
      } else {
        val difference = compareSnapshot(actual, trimSnapshotIndent(expectation.forVersion(compilerVersion)).trimEnd('\n', '\r'), textSnapshotting)
        if (difference != null) failures += "Diagnostic snapshot differs:\n${difference.message}"
      }
    }
    if (autoDiagnostics) {
      val implicit = linkedMapOf<String, String>()
      autoKinds.sortedBy { it.name }.forEach { kind ->
        val capture = result.captures[kind]
        if (capture != null) implicit["__${kind.name.lowercase()}Block"] = capture
        else if (result.succeeded) failures += "The compiler did not provide the default ${kind.name} snapshot."
      }
      implicit["__diagnosticsBlock"] = renderCompilerDiagnostics(sources, result.diagnostics)
      updates += InlineSnapshotUpdate(checkNotNull(autoTarget), "assertCompiler", implicit, autoOriginal)
    }
    if (failures.isNotEmpty()) throw AssertionError(failures.joinToString("\n", prefix = "Compiler assertions failed (Kotlin $compilerVersion):\n"))
    if (updates.isNotEmpty()) {
      try {
        if (updates.size == 1) {
          val update = updates.single()
          recordInlineSnapshots(update.location, update.assertionName, update.values, compilerVersion, if (autoDiagnostics || update.assertionName in setOf("default", "versioned")) false else recordVersion, update.expectedSource)
        } else recordInlineSnapshotBatch(updates, compilerVersion, if (autoDiagnostics) false else recordVersion)
      } catch (error: Exception) {
        throw AssertionError("Could not record compiler snapshots: ${error.message}", error)
      }
      val description = if (updates.size == 1 && hasDiagnosticSnapshot && updates.single().location == diagnosticLocation) "diagnostics" else "compiler snapshots"
      throw AssertionError("Recorded $description; review and rerun the test.")
    }
  }

  private fun expectSuccess(value: Boolean) {
    check(expectedSuccess == null) { "Compilation outcome can only be specified once." }
    expectedSuccess = value
  }

  private fun verifyDiagnostics(actual: List<CompilerDiagnostic>, failures: MutableList<String>, primaryFile: String) {
    val owner = IntArray(actual.size) { -1 }
    fun assign(expectedIndex: Int, visited: BooleanArray): Boolean {
      val expected = expectedDiagnostics[expectedIndex]
      for (index in actual.indices) {
        val diagnostic = actual[index]
        if (visited[index] || diagnostic.severity != expected.severity ||
          !diagnostic.message.contains(expected.messageContains) ||
          (expected.location != null && expected.location != diagnostic.location) ||
          (expected.file != null && diagnostic.location?.substringBeforeLast(':') != expected.file) ||
          (expected.file == null && expected.line == null && expected.column != null && diagnostic.location?.substringBeforeLast(':') != primaryFile) ||
          (expected.line != null && diagnostic.location != "${expected.file ?: primaryFile}:${expected.line}") ||
          (expected.column != null && diagnostic.column != expected.column)) continue
        visited[index] = true
        if (owner[index] == -1 || assign(owner[index], visited)) {
          owner[index] = expectedIndex
          return true
        }
      }
      return false
    }

    expectedDiagnostics.forEachIndexed { index, expected ->
      if (!assign(index, BooleanArray(actual.size))) {
        failures += "Missing ${expected.severity} diagnostic containing '${expected.messageContains}'" +
          (expected.location?.let { " at $it" } ?: expected.line?.let { " on line $it of $primaryFile" } ?: "")
      }
    }
    actual.filterIndexed { index, diagnostic ->
      owner[index] == -1 && diagnostic.severity == CompilerDiagnosticSeverity.ERROR
    }.forEach { diagnostic ->
      failures += "Unexpected ERROR${diagnostic.location?.let { " at $it" } ?: ""}: ${diagnostic.message}"
    }
  }
}

internal data class ExpectedCompilerDiagnostic(
  val severity: CompilerDiagnosticSeverity,
  val messageContains: String,
  val location: String?,
  val line: Int?,
  val file: String?,
  val column: Int?,
)

/** Builder for expected compiler diagnostics. */
public class CompilerDiagnosticExpectations internal constructor(
  private val expected: MutableList<ExpectedCompilerDiagnostic>,
  private val compilerVersion: String,
  private val recordSnapshot: (SnapshotExpectation?, InlineSnapshotLocation?) -> Unit,
  private val recordVersioned: (VersionedSnapshotExpectations.Entry) -> Unit,
) {
  private var versions: VersionedSnapshotExpectations? = null
  public fun default(expected: String? = null, location: InlineSnapshotLocation? = null) {
    (versions ?: VersionedSnapshotExpectations().also { versions = it }).default(expected, location)
  }
  public fun versioned(selector: String, expected: String? = null, location: InlineSnapshotLocation? = null) {
    (versions ?: VersionedSnapshotExpectations().also { versions = it }).versioned(selector, expected, location)
  }
  internal fun finish() { versions?.let { recordVersioned(it.selected(compilerVersion)) } }

  /** Compare or record all diagnostics rendered against the source. */
  internal fun snapshot(expected: String? = null, location: InlineSnapshotLocation? = null) = recordSnapshot(expected?.let(::SnapshotExpectation), location)
  internal fun snapshot(expected: SnapshotExpectation, location: InlineSnapshotLocation? = null) = recordSnapshot(expected, location)
  public fun error(messageContains: String, location: String? = null, line: Int? = null, file: String? = null, column: Int? = null) {
    expect(CompilerDiagnosticSeverity.ERROR, messageContains, location, line, file, column)
  }

  public fun warning(messageContains: String, location: String? = null, line: Int? = null, file: String? = null, column: Int? = null) {
    expect(CompilerDiagnosticSeverity.WARNING, messageContains, location, line, file, column)
  }

  private fun expect(severity: CompilerDiagnosticSeverity, messageContains: String, location: String?, line: Int?, file: String?, column: Int?) {
    require(column == null || column > 0) { "Diagnostic column must be positive." }
    require(file == null || file.isNotBlank()) { "Diagnostic file must not be blank." }
    require(line == null || line > 0) { "Diagnostic line must be positive." }
    require(messageContains.isNotBlank()) { "Expected diagnostic message must not be blank." }
    expected += ExpectedCompilerDiagnostic(severity, messageContains, location, line, file, column)
  }
}

/** A source location to update when recording inline compiler snapshots. */
public data class InlineSnapshotLocation(val file: java.nio.file.Path, val line: Int)

private fun defaultTestSourceRoots(): List<java.nio.file.Path> {
  val project = java.nio.file.Path.of(System.getProperty("user.dir")).toAbsolutePath()
  val projects = listOf(project) + if (java.nio.file.Files.isDirectory(project)) {
    java.nio.file.Files.list(project).use { entries ->
      entries.filter { java.nio.file.Files.isDirectory(it) && !it.fileName.toString().startsWith(".") && it.fileName.toString() != "build" }.toList()
    }
  } else emptyList()
  return projects.flatMap { root ->
    val sourceDirectory = root.resolve("src")
    if (!java.nio.file.Files.isDirectory(sourceDirectory)) emptyList() else java.nio.file.Files.list(sourceDirectory).use { directories ->
      directories.filter { java.nio.file.Files.isDirectory(it) && (it.fileName.toString() == "test" || it.fileName.toString().endsWith("Test")) }
        .flatMap { directory -> java.util.stream.Stream.of(directory.resolve("kotlin"), directory.resolve("java")) }.toList()
    }
  }
}

public fun discoverInlineSnapshotLocation(): InlineSnapshotLocation =
  discoverInlineSnapshotLocation(Throwable().stackTrace, defaultTestSourceRoots())

/** Locate a recording call using explicit source roots, such as a subproject's test sources. */
public fun discoverInlineSnapshotLocation(sourceRoots: List<java.nio.file.Path>): InlineSnapshotLocation =
  discoverInlineSnapshotLocation(Throwable().stackTrace, sourceRoots)

internal fun discoverInlineSnapshotLocation(frames: Array<StackTraceElement>): InlineSnapshotLocation =
  discoverInlineSnapshotLocation(frames, defaultTestSourceRoots())

private fun discoverInlineSnapshotLocation(frames: Array<StackTraceElement>, sourceRoots: List<java.nio.file.Path>): InlineSnapshotLocation {
  val caller = frames.firstNotNullOfOrNull { frame ->
    if (frame.lineNumber <= 0 || frame.fileName == null || frame.className.startsWith("dev.knapshots.testing.compiler.CompilerAssertions")) return@firstNotNullOfOrNull null
    val packagePath = frame.className.substringBeforeLast('.', "").replace('.', '/')
    val matches = sourceRoots.map { it.resolve(packagePath).resolve(frame.fileName).normalize() }
      .filter(java.nio.file.Files::isRegularFile).distinct()
    check(matches.size <= 1) { "Ambiguous test source for ${frame.className}: ${matches.joinToString()}; provide a location explicitly." }
    matches.singleOrNull()?.let { InlineSnapshotLocation(it, frame.lineNumber) }
  }
  return requireNotNull(caller) { "Cannot locate the test source for inline recording; provide location explicitly." }
}

/** Captures a test call site for use after version selection but before compilation. */
public fun deferredInlineSnapshotLocation(location: InlineSnapshotLocation? = null): () -> InlineSnapshotLocation {
  val frames = Throwable().stackTrace
  return { location ?: discoverInlineSnapshotLocation(frames) }
}
