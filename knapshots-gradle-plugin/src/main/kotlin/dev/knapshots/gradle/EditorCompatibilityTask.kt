package dev.knapshots.gradle

import dev.knapshots.testing.compatibility.AndroidStudioProvisioner
import dev.knapshots.testing.compatibility.AndroidStudioReleases
import dev.knapshots.testing.compatibility.IdePlatform
import dev.knapshots.testing.compatibility.IdeKotlinVersion
import dev.knapshots.testing.compatibility.KefsRelease
import dev.knapshots.testing.compatibility.KefsReleases
import groovy.json.JsonSlurper
import groovy.json.JsonOutput
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Runs an external IDE regression suite")
public abstract class EditorCompatibilityTask : DefaultTask() {
  init {
    outputs.upToDateWhen { false }
    skipPreparation.convention(false)
  }

  @get:Input @get:Optional public abstract val ideVersion: Property<String>
  @get:InputFile @get:Optional @get:PathSensitive(PathSensitivity.ABSOLUTE) public abstract val driver: RegularFileProperty
  @get:Input public abstract val testTask: Property<String>
  @get:Input public abstract val scenarios: MapProperty<String, List<String>>
  @get:Input public abstract val preparationTasks: ListProperty<String>
  @get:Input public abstract val skipPreparation: Property<Boolean>
  @get:Internal public abstract val wrapperRoot: DirectoryProperty
  @get:Internal public abstract val scenarioJUnitXml: RegularFileProperty
  @get:Internal public abstract val scenarioReportDirectory: DirectoryProperty
  @get:InputDirectory @get:Optional @get:PathSensitive(PathSensitivity.ABSOLUTE) public abstract val idePath: DirectoryProperty
  @get:InputFile @get:Optional @get:PathSensitive(PathSensitivity.NONE) public abstract val releaseFeed: RegularFileProperty
  @get:Internal public abstract val ideCache: DirectoryProperty
  @get:Input public abstract val useKefs: Property<Boolean>
  @get:Input public abstract val driverEnvironment: MapProperty<String, String>
  @get:Input @get:Optional public abstract val kefsVersion: Property<String>
  @get:Input public abstract val useXvfb: Property<Boolean>
  @get:OutputFile public abstract val reportFile: RegularFileProperty

  @Option(option = "ide-version", description = "Android Studio version, build, or latest-stable")
  public fun ideVersion(value: String) { ideVersion.set(value) }

  @Option(option = "skip-preparation", description = "Use already prepared artifacts without running preparation tasks")
  public fun skipPreparation(value: Boolean) { skipPreparation.set(value) }

  @Option(option = "ide-path", description = "Use a local Android Studio installation")
  public fun idePath(value: String) { idePath.set(project.layout.dir(project.provider { project.file(value) })) }

  @TaskAction public fun runCompatibility() {
    val report = linkedMapOf<String, Any?>("selector" to ideVersion.orNull, "result" to "failed")
    try {
      runCompatibility(report)
      report["result"] = "passed"
    } catch (error: Exception) {
      report["error"] = error.message ?: error.javaClass.name
      throw error
    } finally {
      val file = reportFile.get().asFile.toPath()
      Files.createDirectories(file.parent)
      Files.writeString(file, JsonOutput.prettyPrint(JsonOutput.toJson(report)) + "\n")
    }
  }

  private fun runCompatibility(report: MutableMap<String, Any?>) {
    val local = idePath.orNull?.asFile?.toPath()
    val localBuild = local?.let { installedBuild(it) }
    val selector = ideVersion.orNull ?: localBuild ?: throw GradleException("Specify --ide-version or --ide-path.")
    val customDriver = driver.orNull?.asFile
    val executable = customDriver ?: wrapperRoot.file(if (System.getProperty("os.name").startsWith("Windows")) "gradlew.bat" else "gradlew").get().asFile
    if (!Files.isExecutable(executable.toPath())) throw GradleException("Editor test launcher is not executable: $executable")
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val platform = when {
      os.contains("mac") && arch in setOf("aarch64", "arm64") -> IdePlatform.MAC_ARM64
      os.contains("linux") && arch in setOf("amd64", "x86_64") -> IdePlatform.LINUX_X64
      else -> throw GradleException("Automatic IDE provisioning is unsupported on $os/$arch.")
    }
    val feed = releaseFeed.orNull?.asFile?.inputStream() ?: URI("https://jb.gg/android-studio-releases-list.xml").toURL().openConnection().apply {
      connectTimeout = 60_000; readTimeout = 60_000
    }.getInputStream()
    val release = feed.use { AndroidStudioReleases.select(selector, it, platform) }
    report["androidStudio"] = mapOf("name" to release.name, "version" to release.version, "build" to release.build, "url" to release.url, "sha256" to release.sha256)
    logger.lifecycle("Resolved Android Studio ${release.version} (build ${release.build})")
    fun run(ide: Path) {
      val build = installedBuild(ide)
      if (build != release.build) {
        throw GradleException("Installed IDE does not match Android Studio build ${release.build}: $ide")
      }
      var archive: Path? = null
      var testMonitor: Path? = null
      var ideCompiler: String? = null
      var resolvedKefsVersion: String? = null
      try {
        val args = if (customDriver != null) mutableListOf(executable.absolutePath, "--ide-path", ide.toAbsolutePath().toString())
          else mutableListOf(executable.absolutePath, testTask.get(), "--rerun", "--no-daemon", "--no-configuration-cache")
        val countsFile = if (customDriver == null) {
          val directory = Files.createTempDirectory("knapshots-test-monitor-")
          testMonitor = directory
          val initScript = directory.resolve("monitor.gradle")
          Files.writeString(initScript, """
            gradle.beforeProject { project ->
              project.tasks.withType(org.gradle.api.tasks.testing.Test).configureEach { test ->
                test.afterSuite { descriptor, result ->
                  if (descriptor.parent == null) {
                    def path = System.getenv('KNAPSHOTS_TEST_COUNT_FILE')
                    if (path != null) new File(path).append(result.testCount.toString() + ',' + result.skippedTestCount.toString() + '\n')
                  }
                }
              }
            }
          """.trimIndent())
          args.addAll(listOf("--init-script", initScript.toString()))
          directory.resolve("counts.txt")
        } else null
        if (useKefs.get()) {
          val url = URI("https://plugins.jetbrains.com/api/plugins/26480/updates?size=100").toURL()
          val updates = url.openConnection().apply { connectTimeout = 60_000; readTimeout = 60_000 }.getInputStream().bufferedReader().use { JsonSlurper().parse(it) as List<*> }
          val choices = updates.map { it as Map<*, *> }.map { item ->
            KefsRelease((item["id"] as Number).toLong(), item["version"] as String, item["file"] as String,
              item["since"] as? String, item["until"] as? String, (item["cdate"] as? Number)?.toLong() ?: 0,
              item["approve"] == true, item["listed"] == true, item["hidden"] == true, item["channel"] as? String)
          }
          val selected = KefsReleases.select(release.build, choices, kefsVersion.orNull)
          val artifactPath = selected.file.trimStart('/')
          require(artifactPath.isNotBlank() && !artifactPath.split('/').contains("..") && !artifactPath.contains('\\')) { "Invalid KEFS Marketplace artifact path." }
          archive = Files.createTempFile("knapshots-kefs-", ".zip")
          URI("https://plugins.jetbrains.com/files/$artifactPath").toURL().openStream().use { Files.copy(it, archive, java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
          val compiler = IdeKotlinVersion.discover(ide, release.build, archive)
          resolvedKefsVersion = selected.version
          report["kefsVersion"] = selected.version
          report["ideKotlinVersion"] = compiler
          ideCompiler = compiler
          logger.lifecycle("Resolved KEFS ${selected.version}; IDE Kotlin compiler $compiler")
          if (customDriver != null) args.addAll(listOf("--ide-kotlin-version", compiler, "--kefs-version", selected.version))
          else args.add("-Pknapshots.kefsVersion=${selected.version}")
        }
        if (useXvfb.get()) {
          require(platform == IdePlatform.LINUX_X64) { "Xvfb is only supported on Linux." }
          args.addAll(0, listOf("xvfb-run", "-a"))
        }
        fun execute(command: List<String>, scenario: String): Int {
          val processBuilder = ProcessBuilder(command).directory(executable.parentFile).redirectErrorStream(true)
          processBuilder.environment().putAll(driverEnvironment.get())
          processBuilder.environment()["KNAPSHOTS_EDITOR_SCENARIO"] = scenario
          if (scenario != "preparation") countsFile?.let { processBuilder.environment()["KNAPSHOTS_TEST_COUNT_FILE"] = it.toString() }
          processBuilder.environment()["KNAPSHOTS_IDE_PATH"] = ide.toAbsolutePath().toString()
          processBuilder.environment()["KNAPSHOTS_IDE_RELEASE_BUILD"] = "AI-${release.build}"
          processBuilder.environment()["KNAPSHOTS_IDE_RELEASE_VERSION"] = release.version
          processBuilder.environment()["KNAPSHOTS_IDE_RELEASE_NAME"] = release.name
          ideCompiler?.let { processBuilder.environment()["KNAPSHOTS_IDE_KOTLIN_VERSION"] = it }
          resolvedKefsVersion?.let { processBuilder.environment()["KNAPSHOTS_KEFS_VERSION"] = it }
          archive?.let { processBuilder.environment()["KNAPSHOTS_KEFS_ARCHIVE"] = it.toAbsolutePath().toString() }
          val process = processBuilder.start()
          process.inputStream.bufferedReader().useLines { lines -> lines.forEach { logger.lifecycle(it) } }
          return process.waitFor()
        }
        if (customDriver == null && !skipPreparation.get() && preparationTasks.get().isNotEmpty()) {
          require(preparationTasks.get().all { it.isNotBlank() && !it.startsWith("-") }) { "Editor preparation tasks must be Gradle task names." }
          val command = mutableListOf(executable.absolutePath).apply {
            addAll(preparationTasks.get()); addAll(listOf("--no-daemon", "--no-configuration-cache"))
          }
          if (useXvfb.get()) command.addAll(0, listOf("xvfb-run", "-a"))
          if (execute(command, "preparation") != 0) throw GradleException("Editor compatibility preparation failed for ${release.version}.")
        }
        val selectedScenarios = if (customDriver != null || scenarios.get().isEmpty()) mapOf("default" to emptyList()) else scenarios.get()
        val scenarioResults = linkedMapOf<String, String>()
        report["scenarios"] = scenarioResults
        for ((name, extraArguments) in selectedScenarios) {
          require(name.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]*")) && name != "." && name != "..") { "Invalid editor scenario name: $name" }
          val scenarioXml = if (customDriver == null) scenarioJUnitXml.orNull?.asFile?.toPath() else null
          scenarioXml?.let(Files::deleteIfExists)
          countsFile?.let(Files::deleteIfExists)
          val exitCode = execute(args + extraArguments, name)
          scenarioResults[name] = "failed"
          val destination = scenarioXml?.takeIf(Files::isRegularFile)?.let { source ->
            val target = scenarioReportDirectory.get().asFile.toPath().resolve(name).resolve("junit.xml")
            Files.createDirectories(target.parent)
            Files.copy(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            target
          }
          if (exitCode != 0) throw GradleException("Editor compatibility scenario '$name' failed for ${release.version} (exit $exitCode).")
          if (countsFile != null) {
            val counts = if (Files.isRegularFile(countsFile)) Files.readAllLines(countsFile) else emptyList()
            val executed = counts.sumOf { line ->
              val values = line.split(',').map { it.toLongOrNull() ?: throw GradleException("Invalid test count: $line") }
              if (values.size != 2 || values[0] < values[1] || values[1] < 0) throw GradleException("Invalid test count: $line")
              values[0] - values[1]
            }
            if (executed == 0L) throw GradleException("Editor compatibility scenario '$name' ran no tests; check its test task and filters.")
          }
          if (scenarioXml != null) {
            if (destination == null) throw GradleException("Editor scenario '$name' produced no fresh JUnit report: $scenarioXml")
            validateScenarioReport(destination, name)
          }
          scenarioResults[name] = "passed"
        }
      } finally {
        archive?.let(Files::deleteIfExists)
        testMonitor?.let { directory -> Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) } }
      }
    }
    if (local != null) run(local) else AndroidStudioProvisioner(ideCache.get().asFile.toPath()).useIde(release, platform, ::run)
  }

  private fun installedBuild(ide: Path): String {
    val info = listOf(ide.resolve("Contents/Resources/product-info.json"), ide.resolve("product-info.json"))
      .firstOrNull(Files::isRegularFile) ?: throw GradleException("No product-info.json in $ide")
    val json = JsonSlurper().parse(info.toFile()) as Map<*, *>
    val build = (json["buildNumber"] as? String)?.removePrefix("AI-")
    if (json["name"] != "Android Studio" || build.isNullOrBlank()) {
      throw GradleException("Not a valid Android Studio installation: $ide")
    }
    return build
  }
}
