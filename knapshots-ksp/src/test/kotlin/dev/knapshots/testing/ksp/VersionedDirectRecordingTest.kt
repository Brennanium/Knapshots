package dev.knapshots.testing.ksp

import dev.knapshots.testing.compiler.InlineSnapshotLocation
import dev.knapshots.testing.compiler.SnapshotRecording
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class VersionedDirectRecordingTest {
  @Test fun `records a direct generated snapshot as a versioned block`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  generated(\"shared\")\n}\n")
    val host = KspHost { KspResult(true, mapOf("Out.kt" to "class Out")) }
    assertFailsWith<AssertionError> {
      assertKsp("input", "2.5.0", host, record = SnapshotRecording.MISSING, recordVersion = true) {
        generated("shared", InlineSnapshotLocation(file, 2))
      }
    }
    val recorded = Files.readString(file)
    assertContains(recorded, "default(\"shared\")")
    assertContains(recorded, "versioned(\"2.5.0\",")
    assertKsp("input", "2.5.0", host, record = SnapshotRecording.NONE) {
      generated { default("shared"); versioned("2.5.0", "// FILE: Out.kt\nclass Out") }
    }
  }
  @Test fun `records direct diagnostics as a versioned block`(@TempDir dir: Path) {
    val file = dir.resolve("Test.kt")
    Files.writeString(file, "fun test() {\n  diagnostics(\"shared\")\n}\n")
    val host = KspHost { KspResult(true, emptyMap(), diagnostics = listOf(KspDiagnostic(KspDiagnosticSeverity.WARNING, "notice", "Main.kt", 1, 1))) }
    assertFailsWith<AssertionError> {
      assertKsp("input", "2.5.0", host, record = SnapshotRecording.MISSING, recordVersion = true) {
        diagnostics("shared", InlineSnapshotLocation(file, 2))
      }
    }
    val recorded = Files.readString(file)
    assertContains(recorded, "default(\"shared\")")
    assertContains(recorded, "versioned(\"2.5.0\",")
    assertKsp("input", "2.5.0", host, record = SnapshotRecording.NONE) {
      diagnostics { default("shared"); versioned("2.5.0", "input\n^\nwarning: notice") }
    }
  }

}
