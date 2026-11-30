package dev.knapshots.testing.ksp

import dev.knapshots.testing.compiler.SnapshotRecording
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test

class UnexpectedCompilationFailureTest {
  private val host = KspHost { KspResult(false, emptyMap(), "failure", listOf(KspDiagnostic(KspDiagnosticSeverity.ERROR, "failure"))) }

  @Test fun `entry point cannot hide compilation failure`() {
    val error = assertFailsWith<AssertionError> {
      assertKsp("bad", "2.4.21", host, mainClass = "MainKt", record = SnapshotRecording.NONE)
    }
    assertContains(error.message.orEmpty(), "failed")
  }

  @Test fun `focused output cannot hide compilation failure`() {
    assertFailsWith<AssertionError> { assertKsp("bad", "2.4.21", host, record = SnapshotRecording.NONE) { generated("") } }
  }

  @Test fun `expected failure remains supported`() {
    assertKsp("bad", "2.4.21", host, record = SnapshotRecording.NONE) { fails() }
  }
  @Test fun `warning only cannot hide compilation failure`() {
    val warningOnly = KspHost { KspResult(false, emptyMap(), diagnostics = listOf(KspDiagnostic(KspDiagnosticSeverity.WARNING, "notice"))) }
    assertFailsWith<AssertionError> { assertKsp("bad", "2.4.21", warningOnly, record = SnapshotRecording.NONE) { warning("notice") } }
  }

}
