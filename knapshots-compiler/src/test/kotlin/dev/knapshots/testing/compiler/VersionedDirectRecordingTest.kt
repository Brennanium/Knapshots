package dev.knapshots.testing.compiler

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class VersionedDirectRecordingTest {
  @Test fun `records a direct FIR snapshot as a versioned block`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  fir(\"shared\")\n}\n")
    val host = CompilerHost { CompilerResult(true, captures = mapOf(CompilerSnapshotKind.FIR to "specific")) }
    assertFailsWith<AssertionError> {
      assertCompiler("input", "2.5.0", host, record = SnapshotRecording.MISSING, recordVersion = true) {
        fir("shared", InlineSnapshotLocation(file, 2))
      }
    }
    val recorded = Files.readString(file)
    assertContains(recorded, "default(\"shared\")")
    assertContains(recorded, "versioned(\"2.5.0\",")
    assertCompiler("input", "2.5.0", host, record = SnapshotRecording.NONE) {
      fir { default("shared"); versioned("2.5.0", "specific") }
    }
  }

  @Test fun `records two direct snapshots on one line as versioned blocks`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  fir(\"shared FIR\"); ir(\"shared IR\")\n}\n")
    val host = CompilerHost { CompilerResult(true, captures = mapOf(CompilerSnapshotKind.FIR to "specific FIR", CompilerSnapshotKind.IR to "specific IR")) }
    assertFailsWith<AssertionError> {
      assertCompiler("input", "2.5.0", host, record = SnapshotRecording.MISSING, recordVersion = true) {
        fir("shared FIR", InlineSnapshotLocation(file, 2))
        ir("shared IR", InlineSnapshotLocation(file, 2))
      }
    }
    val recorded = Files.readString(file)
    assertContains(recorded, "default(\"shared FIR\")")
    assertContains(recorded, "default(\"shared IR\")")
    assertContains(recorded, "specific FIR")
    assertContains(recorded, "specific IR")
  }

  @Test fun `records direct diagnostics as a versioned block`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  diagnostics(\"shared\")\n}\n")
    val host = CompilerHost { CompilerResult(true, listOf(CompilerDiagnostic(CompilerDiagnosticSeverity.WARNING, "notice", "Main.kt:1", 1))) }
    assertFailsWith<AssertionError> {
      assertCompiler("input", "2.5.0", host, record = SnapshotRecording.MISSING, recordVersion = true) {
        diagnostics("shared", InlineSnapshotLocation(file, 2))
      }
    }
    val recorded = Files.readString(file)
    assertContains(recorded, "default(\"shared\")")
    assertContains(recorded, "versioned(\"2.5.0\",")
    assertCompiler("input", "2.5.0", host, record = SnapshotRecording.NONE) {
      diagnostics { default("shared"); versioned("2.5.0", "input\n^\nwarning: notice") }
    }
  }
}
