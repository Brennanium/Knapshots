package dev.knapshots.gradle

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertContains
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class KnapshotsPluginTest {
  @Test fun `defaults and explicit selections add the expected modules`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"consumer\"")
    val cases = listOf(
      Triple("", "knapshots-snapshots,knapshots-compiler,knapshots-ksp", ""),
      Triple("recording.set(\"none\")", "knapshots-snapshots,knapshots-compiler,knapshots-ksp", ""),
      Triple("snapshots()", "knapshots-snapshots", ""),
      Triple("compiler(); ksp()", "knapshots-compiler,knapshots-ksp", ""),
      Triple("ksp { version.set(\"2.3.10\") }", "knapshots-ksp", ""),
      Triple("editor { }", "knapshots-snapshots,knapshots-compiler,knapshots-ksp,knapshots-editor-junit", "knapshots-ide-runner"),
      Triple("editor { }; snapshots()", "knapshots-snapshots,knapshots-editor-junit", "knapshots-ide-runner"),
      Triple("editor { enabled.set(false) }; compiler()", "knapshots-compiler", ""),
      Triple("automaticallyAddDependencies.set(false)", "", ""),
    )
    for ((dsl, expectedCompile, expectedRuntime) in cases) {
      Files.writeString(dir.resolve("build.gradle.kts"), """
        plugins { java; id("io.github.brennanium.knapshots") }
        knapshots { $dsl }
        tasks.register("inspect") {
          doLast {
            fun names(config: String) = configurations.getByName(config).dependencies
              .filter { it.group == "io.github.brennanium" }.map { it.name }.joinToString(",")
            check(names("testImplementation") == "$expectedCompile") { names("testImplementation") }
            check(names("testRuntimeOnly") == "$expectedRuntime") { names("testRuntimeOnly") }
            println("FEATURE_SELECTION_OK")
          }
        }
      """.trimIndent())
      val result = GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath()
        .withArguments("inspect", "--stacktrace").build()
      assertContains(result.output, "FEATURE_SELECTION_OK")
    }
  }
}
