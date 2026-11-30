package dev.knapshots.testing.compiler

import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test

class UnexpectedCompilationFailureTest {
  private val host = CompilerHost {
    CompilerResult(false, listOf(CompilerDiagnostic(CompilerDiagnosticSeverity.ERROR, "failure")), mapOf(CompilerSnapshotKind.FIR to "output"))
  }

  @Test fun `legacy capture cannot hide compilation failure`() {
    val error = assertFailsWith<AssertionError> {
      assertCompiler("bad", "2.4.21", host, record = SnapshotRecording.NONE) { fir(SnapshotExpectation("output")) }
    }
    assertContains(error.message.orEmpty(), "Compilation failed")
  }

  @Test fun `focused capture cannot hide compilation failure`() {
    assertFailsWith<AssertionError> { assertCompiler("bad", "2.4.21", host, record = SnapshotRecording.NONE) { fir("output") } }
  }

  @Test fun `expected failure can be asserted without matching diagnostics`() {
    assertCompiler("bad", "2.4.21", host, record = SnapshotRecording.NONE) { fails() }
  }
  @Test fun `warning only cannot hide compilation failure`() {
    val warningOnly = CompilerHost { CompilerResult(false, listOf(CompilerDiagnostic(CompilerDiagnosticSeverity.WARNING, "notice"))) }
    assertFailsWith<AssertionError> { assertCompiler("bad", "2.4.21", warningOnly, record = SnapshotRecording.NONE) { warning("notice") } }
  }

}
