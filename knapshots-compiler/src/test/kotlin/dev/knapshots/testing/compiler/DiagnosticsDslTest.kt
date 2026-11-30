package dev.knapshots.testing.compiler

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class DiagnosticsDslTest {
  private val host = CompilerHost { CompilerResult(false, listOf(
    CompilerDiagnostic(CompilerDiagnosticSeverity.ERROR, "bad", "Main.kt:1", 1),
    CompilerDiagnostic(CompilerDiagnosticSeverity.WARNING, "notice", "Main.kt:1", 1),
  )) }

  @Test fun `direct snapshot compares diagnostics`() {
    assertCompiler("input", "2.4.21", host, record = SnapshotRecording.NONE) {
      diagnostics("input\n^\nerror: bad\n^\nwarning: notice")
    }
  }

  @Test fun `top level and grouped diagnostics accumulate`() {
    assertCompiler("input", "2.4.21", host, record = SnapshotRecording.NONE) {
      error("bad", line = 1)
      diagnostics { warning("notice", line = 1) }
    }
    assertCompiler("input", "2.4.21", host, record = SnapshotRecording.NONE) {
      diagnostics { error("bad", line = 1) }
      warning("notice", line = 1)
    }
    assertFailsWith<IllegalStateException> {
      assertCompiler("input", "2.4.21", host, record = SnapshotRecording.NONE) {
        error("bad"); diagnostics("input")
      }
    }
  }

  @Test fun `direct snapshot is replaced when rerecording`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  diagnostics(\"old\")\n}\n")
    assertFailsWith<AssertionError> {
      assertCompiler("input", "2.4.21", host, record = SnapshotRecording.ALL) {
        diagnostics("old", InlineSnapshotLocation(file, 2))
      }
    }
    assertContains(Files.readString(file), "diagnostics(\"\"\"")
    assertContains(Files.readString(file), "error: bad")
  }
  @Test fun `recording rejects ambiguous variable argument without modifying source`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    val original = "fun test() {\n  diagnostics(expectedText)\n}\n"
    Files.writeString(file, original)
    val error = assertFailsWith<IllegalArgumentException> {
      recordInlineSnapshots(InlineSnapshotLocation(file, 2), "diagnostics", mapOf("expected" to "new"), "2.4.21")
    }
    assertContains(error.message.orEmpty(), "Cannot distinguish")
    kotlin.test.assertEquals(original, Files.readString(file))
  }

}
