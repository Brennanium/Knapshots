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
      Triple("", "knapshots-junit,knapshots-snapshots,knapshots-compiler,knapshots-ksp", ""),
      Triple("recording.set(dev.knapshots.testing.snapshot.SnapshotRecording.NONE)", "knapshots-junit,knapshots-snapshots,knapshots-compiler,knapshots-ksp", ""),
      Triple("snapshots()", "knapshots-junit,knapshots-snapshots", ""),
      Triple("compiler(); ksp()", "knapshots-junit,knapshots-compiler,knapshots-ksp", ""),
      Triple("ksp { version.set(\"2.3.10\") }", "knapshots-junit,knapshots-ksp", ""),
      Triple("editor { }", "knapshots-junit,knapshots-snapshots,knapshots-compiler,knapshots-ksp,knapshots-editor-junit", "knapshots-ide-runner"),
      Triple("editor { }; snapshots()", "knapshots-junit,knapshots-snapshots,knapshots-editor-junit", "knapshots-ide-runner"),
      Triple("editor { enabled.set(false) }; compiler()", "knapshots-junit,knapshots-compiler", ""),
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
  @Test fun `recording enum and command-line property use the same mode`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"consumer\"")
    fun run(setting: String, property: String?, expected: String) {
      Files.writeString(dir.resolve("build.gradle.kts"), """
        import dev.knapshots.testing.snapshot.SnapshotRecording
        plugins { java; id("io.github.brennanium.knapshots") }
        knapshots { automaticallyAddDependencies.set(false); $setting }
        tasks.register("inspect") { doLast {
          val args = tasks.named<Test>("test").get().jvmArgumentProviders.flatMap { it.asArguments() }
          check("-Dknapshots.compiler.record=$expected" in args)
          check("-Dknapshots.ksp.record=$expected" in args)
          check("-Dknapshots.editor.record=$expected" in args)
        } }
      """.trimIndent())
      val args = listOf("inspect") + listOfNotNull(property)
      GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath().withArguments(args).build()
    }
    run("recording.set(SnapshotRecording.ALL)", null, "all")
    run("", "-Pknapshots.recording=FAILED", "failed")
    run("recording.set(SnapshotRecording.NONE)", "-Pknapshots.recording=all", "none")
  }

  @Test fun `KMP JVM tests receive selected dependencies without changing common or native tests`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }; rootProject.name = \"consumer\"")
    val service = dir.resolve("src/jvmMain/resources/META-INF/services/com.google.devtools.ksp.processing.SymbolProcessorProvider")
    Files.createDirectories(service.parent)
    Files.writeString(service, "example.ProcessorProvider\n")
    Files.writeString(dir.resolve("build.gradle.kts"), """
      plugins { kotlin("multiplatform") version "2.4.21"; id("io.github.brennanium.knapshots") }
      kotlin { jvm(); linuxX64() }
      knapshots { compiler(); ksp() }
      tasks.register("inspect") {
        doLast {
          fun names(config: String) = configurations.getByName(config).dependencies
            .filter { it.group == "io.github.brennanium" }.map { it.name }.toSet()
          check(names("jvmTestImplementation") == setOf("knapshots-junit", "knapshots-compiler", "knapshots-ksp"))
          check(names("commonTestImplementation").isEmpty())
          check(names("linuxX64TestImplementation").isEmpty())
          val paths = project.extensions.getByType<dev.knapshots.gradle.KnapshotsExtension>().ksp.processorClasspath
          check(paths.buildDependencies.getDependencies(null).any { it.name == "jvmJar" })
        }
      }
    """.trimIndent())
    GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath().withArguments("inspect", "--stacktrace").build()
  }

  @Test fun `KMP named JVM target selects its processor and ambiguous targets require an explicit selection`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }; rootProject.name = \"consumer\"")
    val service = dir.resolve("src/desktopMain/resources/META-INF/services/com.google.devtools.ksp.processing.SymbolProcessorProvider")
    Files.createDirectories(service.parent)
    Files.writeString(service, "example.ProcessorProvider\n")
    fun check(targets: String, expected: String) {
      Files.writeString(dir.resolve("build.gradle.kts"), """
        plugins { kotlin("multiplatform") version "2.4.21"; id("io.github.brennanium.knapshots") }
        kotlin { $targets }
        knapshots { ksp() }
        tasks.register("inspect") { doLast {
          val paths = project.extensions.getByType<dev.knapshots.gradle.KnapshotsExtension>().ksp.processorClasspath
          val names = paths.buildDependencies.getDependencies(null).map { it.name }.toSet()
          check($expected) { names.toString() }
        } }
      """.trimIndent())
      GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath().withArguments("inspect", "--stacktrace").build()
    }
    check("jvm(\"desktop\")", "\"desktopJar\" in names")
    check("jvm(); jvm(\"desktop\")", "names.isEmpty()")
  }

  @Test fun `compiler version follows applied Kotlin and permits an explicit override`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "pluginManagement { repositories { gradlePluginPortal(); mavenCentral() } }; rootProject.name = \"consumer\"")
    fun check(plugin: String, setup: String, expected: String) {
      Files.writeString(dir.resolve("build.gradle.kts"), """
        plugins { kotlin("$plugin") version "2.4.20"; id("io.github.brennanium.knapshots") }
        ${if (plugin == "multiplatform") "kotlin { jvm() }" else ""}
        knapshots { compiler(); $setup }
        tasks.register("inspect") { doLast {
          val name = if ("$plugin" == "multiplatform") "jvmTestRuntimeOnly" else "testRuntimeOnly"
          val constraints = configurations.getByName(name).dependencyConstraints
          val selected = constraints.single { it.group == "org.jetbrains.kotlin" && it.name == "kotlin-compiler-embeddable" }
          check(selected.versionConstraint.strictVersion == "$expected") { selected.versionConstraint.toString() }
        } }
      """.trimIndent())
      GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath().withArguments("inspect").build()
    }
    check("jvm", "", "2.4.20")
    check("jvm", "compilerPlugin.kotlinVersion.set(\"2.4.21\")", "2.4.21")
    check("multiplatform", "", "2.4.20")
  }

  @Test fun `compiler dependency overrides discovery and explicit artifacts win`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"consumer\"")
    val service = dir.resolve("src/main/resources/META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar")
    Files.createDirectories(service.parent)
    Files.writeString(service, "example.Registrar\n")
    listOf("first.jar", "second.jar", "chosen.jar").forEach { Files.writeString(dir.resolve(it), "fixture") }
    fun build(dependencies: String, selected: String, expected: String?, failure: Boolean = false) {
      Files.writeString(dir.resolve("build.gradle.kts"), """
        plugins { java; id("io.github.brennanium.knapshots") }
        dependencies { $dependencies }
        knapshots { $selected }
        tasks.register("inspect") { doLast {
          val artifact = project.extensions.getByType<dev.knapshots.gradle.KnapshotsExtension>().compilerPlugin.artifact.get().asFile
          println("COMPILER_ARTIFACT=" + artifact.name)
        } }
      """.trimIndent())
      val runner = GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath().withArguments("inspect")
      val result = if (failure) runner.buildAndFail() else runner.build()
      if (expected != null) assertContains(result.output, expected)
    }
    build("", "compilerPlugin { implementation(files(\"first.jar\")) }", "COMPILER_ARTIFACT=first.jar")
    val multiple = "compilerPlugin { implementation(files(\"first.jar\", \"second.jar\")) }"
    build("", multiple, "The compiler plugin implementation must resolve to exactly one JAR; found 2", failure = true)
    build("", multiple + "; compilerPlugin.artifact.set(layout.projectDirectory.file(\"chosen.jar\"))", "COMPILER_ARTIFACT=chosen.jar")
  }

  @Test fun `discovers a single compiler plugin module and diagnoses ambiguity`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"consumer\"; include(\":tests\", \":alpha\", \":beta\")")
    listOf("alpha", "beta", "tests").forEach { Files.createDirectories(dir.resolve(it)) }
    listOf("alpha", "beta").forEach { Files.writeString(dir.resolve(it).resolve("build.gradle.kts"), "plugins { java }") }
    fun register(name: String) {
      val service = dir.resolve("$name/src/main/resources/META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar")
      Files.createDirectories(service.parent)
      Files.writeString(service, "example.Registrar\n")
    }
    fun build(override: String = "", failure: Boolean = false): String {
      Files.writeString(dir.resolve("tests/build.gradle.kts"), """
        plugins { java; id("io.github.brennanium.knapshots") }
        knapshots { automaticallyAddDependencies.set(false); $override }
        val artifact = knapshots.compilerPlugin.artifact
        tasks.register("inspect") { val file = artifact; inputs.file(file); doLast { println("SELECTED=" + file.get().asFile.name) } }
      """.trimIndent())
      val runner = GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath()
        .withArguments(":tests:inspect", "--configuration-cache")
      return (if (failure) runner.buildAndFail() else runner.build()).output
    }
    register("alpha")
    assertContains(build(), "SELECTED=alpha.jar")
    assertContains(build(), "Configuration cache entry reused")
    register("beta")
    assertContains(build(failure = true), "Multiple compiler plugins found: :alpha, :beta")
    assertContains(build("compilerPlugin { implementation(project(\":beta\")) }"), "SELECTED=beta.jar")
  }

  @Test fun `discovers sibling KSP processor and its transitive runtime dependency`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"consumer\"; include(\":tests\", \":first\", \":second\", \":support\")")
    listOf("tests", "first", "second", "support").forEach { Files.createDirectories(dir.resolve(it)) }
    Files.writeString(dir.resolve("first/build.gradle.kts"), "plugins { `java-library` }; dependencies { implementation(project(\":support\")) }")
    listOf("second", "support").forEach { Files.writeString(dir.resolve("$it/build.gradle.kts"), "plugins { `java-library` }") }
    fun register(name: String) {
      val service = dir.resolve("$name/src/main/resources/META-INF/services/com.google.devtools.ksp.processing.SymbolProcessorProvider")
      Files.createDirectories(service.parent)
      Files.writeString(service, "example.Provider\n")
    }
    fun build(override: String = "", failure: Boolean = false): String {
      Files.writeString(dir.resolve("tests/build.gradle.kts"), """
        plugins { java; id("io.github.brennanium.knapshots") }
        knapshots { automaticallyAddDependencies.set(false); $override }
        val processorFiles = knapshots.ksp.processorClasspath
        tasks.register("inspect") {
          val filesToInspect = processorFiles
          inputs.files(filesToInspect)
          doLast { println("PROCESSORS=" + filesToInspect.files.map { it.name }.sorted().joinToString(",")) }
        }
      """.trimIndent())
      val runner = GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath()
        .withArguments(":tests:inspect", "--configuration-cache")
      return (if (failure) runner.buildAndFail() else runner.build()).output
    }
    register("first")
    assertContains(build(), "PROCESSORS=first.jar,support.jar")
    assertContains(build(), "Configuration cache entry reused")
    register("second")
    assertContains(build(failure = true), "Multiple KSP processors found: :first, :second")
    assertContains(build("ksp { implementation(project(\":second\")) }"), "PROCESSORS=second.jar")
    assertContains(build("compiler()"), "PROCESSORS=")
    Files.writeString(dir.resolve("tests/manual.jar"), "fixture")
    assertContains(build("ksp { processorClasspath.from(files(\"manual.jar\")) }"), "PROCESSORS=manual.jar")
  }

  @Test fun `compiler plugin options reach the test process`(@TempDir dir: Path) {
    Files.writeString(dir.resolve("settings.gradle.kts"), "rootProject.name = \"consumer\"")
    Files.writeString(dir.resolve("build.gradle.kts"), """
      plugins { java; id("io.github.brennanium.knapshots") }
      knapshots {
        automaticallyAddDependencies.set(false)
        compilerPlugin { id.set("example.compiler"); option("diagnostic", "value = with spaces") }
      }
      tasks.register("inspect") { doLast {
        val args = tasks.named<Test>("test").get().jvmArgumentProviders.flatMap { it.asArguments() }
        check("-Dknapshots.compiler.pluginOption.diagnostic=value = with spaces" in args)
      } }
    """.trimIndent())
    GradleRunner.create().withProjectDir(dir.toFile()).withPluginClasspath().withArguments("inspect").build()
  }

}
