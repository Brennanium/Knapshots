package dev.knapshots.gradle

import dev.knapshots.testing.compatibility.CompatibilityResult
import dev.knapshots.testing.compatibility.CompatibilityStatus
import java.io.File
import java.nio.file.Files

/** Runs a fresh JVM test invocation, and rejects missing or incorrectly selected tests/toolchains. */
internal fun runDefaultCompilerTest(
  root: File,
  wrapperRoot: File,
  testTask: String,
  version: String,
  environment: Map<String, String>,
  log: (String) -> Unit,
): CompatibilityResult {
  require(version.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid Kotlin version: $version" }
  require(testTask.matches(Regex(":(?:[A-Za-z0-9_.-]+:)*[A-Za-z0-9_.-]+"))) { "Use an absolute Gradle test task path: $testTask" }
  val projectPath = testTask.substringBeforeLast(':').ifEmpty { ":" }
  val rootPath = root.canonicalPath.replace("\\", "\\\\").replace("'", "\\'")
  val init = Files.createTempFile("knapshots-compiler-matrix-", ".gradle")
  try {
    Files.writeString(init, """
      gradle.settingsEvaluated { settings ->
        if (settings.settingsDir.canonicalFile == new File('$rootPath').canonicalFile) {
          settings.pluginManagement.resolutionStrategy.eachPlugin {
            if (requested.id.id.startsWith('org.jetbrains.kotlin.')) useVersion('$version')
          }
        }
      }
      gradle.beforeProject { p ->
        if (p.rootProject.projectDir.canonicalFile == new File('$rootPath').canonicalFile && p.path == '$projectPath') {
          ['org.jetbrains.kotlin.jvm', 'org.jetbrains.kotlin.multiplatform'].each { id ->
            p.pluginManager.withPlugin(id) {
              def plugin = p.plugins.findPlugin(id)
              def type = Class.forName('org.jetbrains.kotlin.gradle.plugin.KotlinPluginWrapperKt', false, plugin.class.classLoader)
              def actual = type.getMethod('getKotlinPluginVersion', org.gradle.api.Project).invoke(null, p)
              println('KNAPSHOTS_INTERNAL_KOTLIN_VERSION ' + actual)
            }
          }
          p.tasks.withType(org.gradle.api.tasks.testing.Test).configureEach { task ->
            if (task.path == '$testTask') {
              afterSuite { descriptor, result ->
                if (descriptor.parent == null) println('KNAPSHOTS_INTERNAL_TEST_COUNT ' + (result.testCount - result.skippedTestCount))
              }
            }
          }
        }
      }
    """.trimIndent())
    val wrapper = File(wrapperRoot, if (System.getProperty("os.name").startsWith("Windows")) "gradlew.bat" else "gradlew")
    require(wrapper.isFile) { "Gradle wrapper not found: $wrapper" }
    val process = ProcessBuilder(wrapper.absolutePath, "--project-dir", root.absolutePath, testTask, "--init-script", init.toString(), "--rerun-tasks", "--no-configuration-cache")
      .directory(root).redirectErrorStream(true).also { it.environment().putAll(environment) }.start()
    val versions = mutableListOf<String>()
    var tests = 0L
    process.inputStream.bufferedReader().useLines { lines -> lines.forEach { line ->
      when {
        line.startsWith("KNAPSHOTS_INTERNAL_KOTLIN_VERSION ") -> versions += line.substringAfter(' ')
        line.startsWith("KNAPSHOTS_INTERNAL_TEST_COUNT ") -> tests += line.substringAfter(' ').toLong()
        else -> log(line)
      }
    } }
    val exit = process.waitFor()
    val ok = exit == 0 && versions.isNotEmpty() && versions.all { it == version } && tests > 0
    val detail = when {
      exit != 0 -> "Gradle test task failed (exit $exit)."
      versions.isEmpty() -> "No Kotlin JVM or Multiplatform plugin was detected in $projectPath."
      versions.any { it != version } -> "Expected Kotlin $version but detected ${versions.distinct().joinToString()}."
      tests == 0L -> "No tests ran in $testTask."
      else -> "Kotlin $version; $tests tests executed."
    }
    log(detail)
    return CompatibilityResult(mapOf("jvm" to if (ok) CompatibilityStatus.PASSED else CompatibilityStatus.FAILED), detail)
  } finally {
    Files.deleteIfExists(init)
  }
}
