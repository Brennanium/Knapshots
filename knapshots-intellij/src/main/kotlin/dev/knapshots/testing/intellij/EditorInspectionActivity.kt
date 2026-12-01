package dev.knapshots.testing.intellij

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerEx
import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.DumbService
import com.intellij.openapi.project.Project
import com.intellij.openapi.roots.ProjectFileIndex
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiManager
import dev.knapshots.testing.editor.DiagnosticSeverity
import dev.knapshots.testing.editor.EditorDiagnostic
import dev.knapshots.testing.editor.EditorRequest
import dev.knapshots.testing.editor.ReferenceObservation
import dev.knapshots.testing.ide.EditorInspectionProtocol
import dev.knapshots.testing.ide.EditorInspectionResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.nio.file.Files
import java.nio.file.Path

/**
 * IDE-side half of Knapshots' editor protocol.
 *
 * The process launcher supplies the project, request, and response paths through environment
 * variables. This activity ignores every other opened IDE project, letting a runner launch a
 * hermetic inspection without altering a developer's ordinary IDE session.
 */
public class EditorInspectionActivity : ProjectActivity {
  override suspend fun execute(project: Project) {
    val requestPath = setting("KNAPSHOTS_EDITOR_REQUEST", "knapshots.editor.request")?.let(Path::of)
      ?: return logIgnored(project, "missing inspection request setting")
    val responsePath = setting("KNAPSHOTS_EDITOR_RESPONSE", "knapshots.editor.response")?.let(Path::of)
      ?: return logIgnored(project, "missing inspection response setting")
    val expectedProject = setting("KNAPSHOTS_EDITOR_PROJECT", "knapshots.editor.project")?.let(Path::of)
      ?: return logIgnored(project, "missing inspected-project setting")
    val projectPath = project.basePath?.let(Path::of)
      ?: return logIgnored(project, "project has no base path")
    if (!samePath(projectPath, expectedProject)) {
      return logIgnored(project, "opened project does not match $expectedProject")
    }
    logger.info("Starting Knapshots inspection for $projectPath")

    val request = try {
      EditorInspectionProtocol.readRequest(requestPath)
    } catch (error: Exception) {
      writeAndExit(responsePath, EditorInspectionResponse.Failed("Could not read editor request: ${error.message}"))
      return
    }

    try {
      inspect(project, expectedProject, request, responsePath)
    } catch (error: CancellationException) {
      throw error
    } catch (error: Exception) {
      writeAndExit(responsePath, EditorInspectionResponse.Failed("IDE inspection failed: ${error.javaClass.name}: ${error.message}"))
    }
  }

  private suspend fun inspect(
    project: Project,
    projectDirectory: Path,
    request: EditorRequest,
    responsePath: Path,
  ) {
    val sourcePaths = request.sources.map { source ->
      projectDirectory.resolve("src/main/kotlin").resolve(source.fileName).normalize()
    }
    val missing = sourcePaths.filterNot(Files::isRegularFile)
    if (missing.isNotEmpty()) {
      writeAndExit(responsePath, EditorInspectionResponse.Failed("Generated source files are missing: ${missing.joinToString()}"))
      return
    }
    ApplicationManager.getApplication().invokeLater {
      if (project.isDisposed) return@invokeLater
      sourcePaths.forEach { source ->
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source)?.let { virtualFile ->
          FileEditorManager.getInstance(project).openFile(virtualFile, true)
        }
      }
    }

    val deadline = System.currentTimeMillis() + READY_TIMEOUT_MILLIS
    var lastPending = "waiting for project import and indexing"
    var lastHighlightRestart = 0L
    var experimentalLastPsiRefresh = 0L
    var refreshedQuailPsi = false
    val ideBuild = ApplicationInfo.getInstance().build
    while (System.currentTimeMillis() < deadline && !project.isDisposed) {
      delay(POLL_INTERVAL_MILLIS)
      if (DumbService.isDumb(project)) {
        lastPending = "waiting for indexing"
        continue
      }
      if (request.captureDiagnostics && System.currentTimeMillis() - lastHighlightRestart >= HIGHLIGHT_RESTART_INTERVAL_MILLIS) {
        lastHighlightRestart = System.currentTimeMillis()
        restartHighlighting(project, sourcePaths)
        lastPending = "waiting for editor highlighting"
        continue
      }
      // Quail can retain stale PSI after the compiler plugin becomes available during import.
      // Retry once for that IDE, and only while waiting for a positive reference assertion.
      val waitingForReference = lastPending.startsWith("waiting for readiness reference") ||
        lastPending.startsWith("waiting for expected reference")
      val automaticRefresh = shouldRefreshQuailPsi(ideBuild.productCode, ideBuild.baselineVersion, waitingForReference, refreshedQuailPsi)
      val experimentalRefresh = waitingForReference && System.getenv("KNAPSHOTS_EXPERIMENTAL_REFRESH_PSI") == "true" &&
        System.currentTimeMillis() - experimentalLastPsiRefresh >= 20_000
      if (automaticRefresh || experimentalRefresh) {
        refreshedQuailPsi = true
        experimentalLastPsiRefresh = System.currentTimeMillis()
        ApplicationManager.getApplication().invokeLater {
          if (!project.isDisposed) {
            logger.info(if (automaticRefresh) "Refreshing PSI caches for Android Studio 261" else "Experimental PSI cache invalidation")
            PsiManager.getInstance(project).dropPsiCaches()
            restartHighlighting(project, sourcePaths)
          }
        }
        lastHighlightRestart = System.currentTimeMillis()
        lastPending = "waiting for editor highlighting after PSI refresh"
        continue
      }
      when (val attempt = inspectWhenReady(project, sourcePaths, request)) {
        is InspectionAttempt.Pending -> if (lastPending != attempt.reason) {
          lastPending = attempt.reason
          logger.info("Knapshots inspection for $projectDirectory: $lastPending")
        }
        is InspectionAttempt.Completed -> {
          logger.info("Knapshots inspection completed for $projectDirectory")
          writeAndExit(responsePath, attempt.response)
          return
        }
      }
    }
    // Positive reference checks wait for asynchronous IDE plugins, but if they never resolve,
    // return the final observations so the test reports the actual failed assertion.
    if (request.expectedResolvedReferences.isNotEmpty() && !project.isDisposed) {
      val final = inspectWhenReady(project, sourcePaths, request.copy(expectedResolvedReferences = emptySet()))
      if (final is InspectionAttempt.Completed) {
        writeAndExit(responsePath, final.response)
        return
      }
    }
    logger.warn("Knapshots inspection timed out for $projectDirectory: $lastPending")
    writeAndExit(responsePath, EditorInspectionResponse.Failed("IDE inspection timed out: $lastPending"))
  }

  // The selected Android Studio platform still exposes this synchronous read helper. Keep the
  // adapter's platform-specific compatibility point isolated until the newer API is available
  // across the supported IDE range.
  @Suppress("DEPRECATION")
  private fun inspectWhenReady(
    project: Project,
    sourcePaths: List<Path>,
    request: EditorRequest,
  ): InspectionAttempt = ReadAction.compute<InspectionAttempt, Throwable> {
    val files = sourcePaths.map { path ->
      val virtualFile = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path)
        ?: return@compute InspectionAttempt.Pending("waiting for source file $path")
      if (!ProjectFileIndex.getInstance(project).isInSourceContent(virtualFile)) {
        return@compute InspectionAttempt.Pending("waiting for Gradle source roots for ${virtualFile.name}")
      }
      val psi = PsiManager.getInstance(project).findFile(virtualFile)
        ?: return@compute InspectionAttempt.Pending("waiting for PSI for ${virtualFile.name}")
      val document = FileDocumentManager.getInstance().getDocument(virtualFile)
        ?: return@compute InspectionAttempt.Pending("waiting for document for ${virtualFile.name}")
      InspectionFile(psi, document)
    }

    if (request.captureDiagnostics) {
      val analyzer = DaemonCodeAnalyzerEx.getInstanceEx(project)
      val incomplete = files.firstOrNull { file -> !analyzer.isErrorAnalyzingFinished(file.psi) }
      if (incomplete != null) return@compute InspectionAttempt.Pending("waiting for highlighting for ${incomplete.psi.name}")
    }

    val pendingReadiness = request.readinessReferences.firstOrNull { reference(files, it) !is ReferenceObservation.Resolved }
    if (pendingReadiness != null) return@compute InspectionAttempt.Pending("waiting for readiness reference '$pendingReadiness'")
    val pendingExpected = request.expectedResolvedReferences.firstOrNull { reference(files, it) !is ReferenceObservation.Resolved }
    if (pendingExpected != null) return@compute InspectionAttempt.Pending("waiting for expected reference '$pendingExpected'")
    val diagnostics = if (request.captureDiagnostics) files.flatMap { file -> diagnostics(project, file) } else null
    val references = request.referenceExpressions.associateWith { expression -> reference(files, expression) }
    InspectionAttempt.Completed(EditorInspectionResponse.Completed(diagnostics, references))
  }

  private fun diagnostics(project: Project, file: InspectionFile): List<EditorDiagnostic> {
    val diagnostics = mutableListOf<EditorDiagnostic>()
    DaemonCodeAnalyzerEx.processHighlights(
      file.document,
      project,
      HighlightSeverity.WARNING,
      0,
      file.document.textLength,
    ) { highlight ->
      val offset = highlight.actualStartOffset.coerceIn(0, file.document.textLength)
      val line = file.document.getLineNumber(offset)
      diagnostics += EditorDiagnostic(
        severity = when (highlight.severity) {
          HighlightSeverity.ERROR -> DiagnosticSeverity.ERROR
          HighlightSeverity.WARNING, HighlightSeverity.WEAK_WARNING -> DiagnosticSeverity.WARNING
          else -> DiagnosticSeverity.INFO
        },
        message = highlight.description ?: "<no description>",
        location = "${file.psi.name}:${line + 1}:${offset - file.document.getLineStartOffset(line) + 1}",
      )
      true
    }
    return diagnostics
  }

  private fun reference(files: List<InspectionFile>, expression: String): ReferenceObservation {
    val matches = files.flatMap { file -> occurrences(file.psi.text, expression).map { offset -> file to offset } }
    if (matches.isEmpty()) return ReferenceObservation.Unavailable("Expression was not found in generated sources: $expression")
    if (matches.size > 1) return ReferenceObservation.Unavailable("Expression is ambiguous in generated sources: $expression")
    val finalName = expression.substringAfterLast('.')
    if (finalName.isBlank()) return ReferenceObservation.Unavailable("Expression has no final reference: $expression")
    val (file, start) = matches.single()
    val element = file.psi.findElementAt(start + expression.length - finalName.length)?.parent
      ?: return ReferenceObservation.Unavailable("Could not find a reference element for: $expression")
    val references = element.references
    if (references.isEmpty()) return ReferenceObservation.Unavailable("Element has no reference for: $expression")
    val target = references.firstNotNullOfOrNull { it.resolve() }
    return if (target == null) ReferenceObservation.Unresolved else ReferenceObservation.Resolved(target.text)
  }

  private fun occurrences(text: String, expression: String): Sequence<Int> = sequence {
    var offset = text.indexOf(expression)
    while (offset >= 0) {
      yield(offset)
      offset = text.indexOf(expression, offset + expression.length)
    }
  }

  private fun samePath(left: Path, right: Path): Boolean = try {
    left.toRealPath() == right.toRealPath()
  } catch (_: Exception) {
    left.toAbsolutePath().normalize() == right.toAbsolutePath().normalize()
  }

  private fun setting(environment: String, property: String): String? =
    System.getenv(environment) ?: System.getProperty(property)

  private fun restartHighlighting(project: Project, sourcePaths: List<Path>) {
    ApplicationManager.getApplication().invokeLater {
      if (project.isDisposed) return@invokeLater
      sourcePaths.forEach { source ->
        val file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(source) ?: return@forEach
        FileEditorManager.getInstance(project).openFile(file, true)
        PsiManager.getInstance(project).findFile(file)?.let {
          DaemonCodeAnalyzerEx.getInstanceEx(project).restart(it)
        }
      }
    }
  }

  private fun logIgnored(project: Project, reason: String) {
    logger.info("Ignoring project '${project.basePath}' for Knapshots inspection: $reason")
  }

  private fun writeAndExit(path: Path, response: EditorInspectionResponse) {
    try {
      EditorInspectionProtocol.writeResponse(response, path)
    } finally {
      ApplicationManager.getApplication().invokeLater {
        ApplicationManager.getApplication().exit(true, true, false)
      }
    }
  }

  private data class InspectionFile(
    val psi: PsiFile,
    val document: com.intellij.openapi.editor.Document,
  )

  private sealed interface InspectionAttempt {
    data class Pending(val reason: String) : InspectionAttempt
    data class Completed(val response: EditorInspectionResponse.Completed) : InspectionAttempt
  }

  private companion object {
    val logger: Logger = Logger.getInstance(EditorInspectionActivity::class.java)
    const val POLL_INTERVAL_MILLIS: Long = 2_000
    const val HIGHLIGHT_RESTART_INTERVAL_MILLIS: Long = 30_000
    const val READY_TIMEOUT_MILLIS: Long = 10 * 60 * 1_000
  }
}

/** A single PSI refresh is needed only for Quail while a positive reference remains unresolved. */
internal fun shouldRefreshQuailPsi(productCode: String?, baseline: Int, waitingForReference: Boolean, refreshed: Boolean): Boolean =
  productCode == "AI" && baseline == 261 && waitingForReference && !refreshed
