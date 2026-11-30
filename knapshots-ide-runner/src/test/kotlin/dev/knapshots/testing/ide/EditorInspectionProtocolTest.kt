package dev.knapshots.testing.ide

import dev.knapshots.testing.editor.DiagnosticSeverity
import dev.knapshots.testing.editor.EditorDiagnostic
import dev.knapshots.testing.editor.EditorRequest
import dev.knapshots.testing.editor.EditorSource
import dev.knapshots.testing.editor.ReferenceObservation
import java.nio.file.Files
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class EditorInspectionProtocolTest {
  @Test fun `request round trip preserves source text and requested observations`(@TempDir directory: Path) {
    val request = EditorRequest(
      sources = listOf(EditorSource("src/Example.kt", "val greeting = \"héllo=world\"")),
      referenceExpressions = linkedSetOf("greeting.length", "greeting"),
      captureDiagnostics = true,
      readinessReferences = setOf("greeting.length"),
      expectedResolvedReferences = setOf("greeting"),
    )
    val path = directory.resolve("request.properties")

    EditorInspectionProtocol.writeRequest(request, path)

    assertEquals(request, EditorInspectionProtocol.readRequest(path))
  }

  @Test fun `response round trip preserves unavailable states and unavailable diagnostics`(@TempDir directory: Path) {
    val response: EditorInspectionResponse = EditorInspectionResponse.Completed(
      diagnostics = null,
      references = mapOf(
        "valid" to ReferenceObservation.Resolved("example.Valid"),
        "missing" to ReferenceObservation.Unresolved,
        "busy" to ReferenceObservation.Unavailable("Indexing has not finished"),
      ),
    )
    val path = directory.resolve("response.properties")

    EditorInspectionProtocol.writeResponse(response, path)

    assertEquals(response, EditorInspectionProtocol.readResponse(path))
  }

  @Test fun `response round trip preserves diagnostics and failures`(@TempDir directory: Path) {
    val completed: EditorInspectionResponse = EditorInspectionResponse.Completed(
      diagnostics = listOf(EditorDiagnostic(DiagnosticSeverity.ERROR, "Unknown symbol", "Example.kt:2:4")),
      references = emptyMap(),
    )
    val completePath = directory.resolve("complete.properties")
    EditorInspectionProtocol.writeResponse(completed, completePath)
    assertEquals(completed, EditorInspectionProtocol.readResponse(completePath))

    val failed: EditorInspectionResponse = EditorInspectionResponse.Failed("IDE process timed out")
    val failedPath = directory.resolve("failed.properties")
    EditorInspectionProtocol.writeResponse(failed, failedPath)
    assertEquals(failed, EditorInspectionProtocol.readResponse(failedPath))
  }

  @Test fun `malformed inputs are rejected rather than treated as empty observations`(@TempDir directory: Path) {
    val path = directory.resolve("broken.properties")
    Files.writeString(path, "version=${EditorInspectionProtocol.VERSION}\nkind=response\nstatus=completed\ndiagnosticsAvailable=false\ndiagnostics=1\nreferences=0\n")

    val failure = assertFailsWith<IllegalArgumentException> { EditorInspectionProtocol.readResponse(path) }
    assertEquals("An IDE response cannot include diagnostics when diagnostics are unavailable.", failure.message)
  }

  @Test fun `requests must include readiness fields`(@TempDir directory: Path) {
    val path = directory.resolve("request.properties")
    val request = EditorRequest(listOf(EditorSource("Example.kt", "class Example")), emptySet(), false)
    EditorInspectionProtocol.writeRequest(request, path)
    Files.writeString(path, Files.readString(path).lineSequence().filterNot { it.startsWith("readinessReferences=") }.joinToString("\n"))
    assertFailsWith<IllegalArgumentException> { EditorInspectionProtocol.readRequest(path) }
  }

  @Test fun `old protocol versions are rejected rather than losing readiness semantics`(@TempDir directory: Path) {
    val path = directory.resolve("old.properties")
    val request = EditorRequest(listOf(EditorSource("Example.kt", "class Example")), emptySet(), false,
      readinessReferences = setOf("Example.generated"))
    EditorInspectionProtocol.writeRequest(request, path)
    Files.writeString(path, Files.readString(path).replace("version=${EditorInspectionProtocol.VERSION}", "version=1"))
    assertFailsWith<IllegalArgumentException> { EditorInspectionProtocol.readRequest(path) }
  }
}
