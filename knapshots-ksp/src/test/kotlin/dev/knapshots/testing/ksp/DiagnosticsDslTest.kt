package dev.knapshots.testing.ksp

import dev.knapshots.testing.compiler.InlineSnapshotLocation
import dev.knapshots.testing.compiler.SnapshotRecording
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DiagnosticsDslTest {
  private val host = KspHost { KspResult(false, emptyMap(), diagnostics = listOf(
    KspDiagnostic(KspDiagnosticSeverity.ERROR, "bad", "Main.kt", 1, 1),
    KspDiagnostic(KspDiagnosticSeverity.WARNING, "notice", "Main.kt", 1, 1),
  )) }

  @Test fun `direct snapshot compares diagnostics`() {
    assertKsp("input", "2.4.21", host, record = SnapshotRecording.NONE) {
      diagnostics("input\n^\nerror: bad\n^\nwarning: notice")
    }
  }

  @Test fun `top level and grouped diagnostics accumulate`() {
    assertKsp("input", "2.4.21", host, record = SnapshotRecording.NONE) {
      error("bad", line = 1)
      diagnostics { warning("notice", line = 1) }
    }
    assertKsp("input", "2.4.21", host, record = SnapshotRecording.NONE) {
      diagnostics { error("bad", line = 1) }
      warning("notice", line = 1)
    }
    assertFailsWith<IllegalStateException> {
      assertKsp("input", "2.4.21", host, record = SnapshotRecording.NONE) {
        error("bad"); diagnostics("input")
      }
    }
  }

  @Test fun `unstructured output check is focused and supports version overrides`() {
    val output = KspHost { KspResult(true, emptyMap(), "processor output") }
    assertKsp("input", "2.4.21", output, record = SnapshotRecording.NONE) { outputContains("processor") }
    assertKsp("input", "2.4.21", output, record = SnapshotRecording.NONE) {
      default { outputContains("wrong") }
      versioned("2.4.*") { outputContains("processor") }
    }
    assertFailsWith<AssertionError> {
      assertKsp("input", "2.4.21", output, record = SnapshotRecording.NONE) { outputContains("missing") }
    }
  }

  @Test fun `direct snapshot is replaced when rerecording`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  diagnostics(\"old\")\n}\n")
    assertFailsWith<AssertionError> {
      assertKsp("input", "2.4.21", host, record = SnapshotRecording.ALL) {
        diagnostics("old", InlineSnapshotLocation(file, 2))
      }
    }
    assertContains(Files.readString(file), "diagnostics(\"\"\"")
    assertContains(Files.readString(file), "error: bad")
  }
}
