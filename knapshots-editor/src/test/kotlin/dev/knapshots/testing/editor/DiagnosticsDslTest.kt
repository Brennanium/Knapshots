package dev.knapshots.testing.editor

import dev.knapshots.testing.snapshot.SnapshotRecording
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DiagnosticsDslTest {
  private val host = EditorSourceHost { object : EditorObservations {
    override fun diagnostics() = listOf(EditorDiagnostic(DiagnosticSeverity.ERROR, "bad", "Test.kt:1:1"), EditorDiagnostic(DiagnosticSeverity.WARNING, "notice", "Test.kt:1:1"))
    override fun reference(expression: String) = ReferenceObservation.Unresolved
  } }

  @Test fun `direct snapshot compares diagnostics`() {
    assertEditor("input", host, record = SnapshotRecording.NONE) { diagnostics("input\n^\nerror: bad\n^\nwarning: notice") }
  }

  @Test fun `top level and grouped diagnostics accumulate`() {
    assertEditor("input", host, record = SnapshotRecording.NONE) {
      error("bad", line = 1)
      diagnostics { warning("notice", line = 1) }
    }
    assertEditor("input", host, record = SnapshotRecording.NONE) {
      diagnostics { error("bad", line = 1) }
      warning("notice", line = 1)
    }
    assertFailsWith<IllegalStateException> {
      assertEditor("input", host, record = SnapshotRecording.NONE) { error("bad"); diagnostics("input") }
    }
  }

  @Test fun `direct snapshot is replaced when rerecording`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  diagnostics(\"old\")\n}\n")
    assertFailsWith<AssertionError> {
      assertEditor("input", host, record = SnapshotRecording.ALL) { diagnostics("old", EditorSnapshotLocation(file, 2)) }
    }
    assertContains(Files.readString(file), "diagnostics(\"\"\"")
    assertContains(Files.readString(file), "error: bad")
  }
}
