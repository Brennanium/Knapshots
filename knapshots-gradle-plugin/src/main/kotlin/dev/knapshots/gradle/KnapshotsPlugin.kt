package dev.knapshots.gradle

import org.gradle.api.Plugin
import org.gradle.api.Project

/** Convenience entry point that adds the selected testing modules to the test classpath. */
public class KnapshotsPlugin : Plugin<Project> {
  override fun apply(project: Project) {
    project.pluginManager.apply(KnapshotsCompatibilityPlugin::class.java)
    val config = project.extensions.getByType(KnapshotsExtension::class.java)
    config.automaticallyAddDependencies.convention(true)
    val version = java.util.Properties().apply {
      KnapshotsPlugin::class.java.getResourceAsStream("/dev/knapshots/gradle/version.properties")!!.use(::load)
    }.getProperty("version")
    project.afterEvaluate {
      if (!config.automaticallyAddDependencies.get()) return@afterEvaluate
      val selected = config.selectedFeatures.ifEmpty { setOf("snapshots", "compiler", "ksp") }
      // JVM test tasks own their corresponding dependency buckets in both JVM and KMP builds.
      // Do not add JVM-only test libraries to commonTest or Native configurations.
      val targets = project.tasks.withType(org.gradle.api.tasks.testing.Test::class.java)
        .mapNotNull { task ->
          val implementation = project.configurations.findByName("${task.name}Implementation") ?: return@mapNotNull null
          val runtime = project.configurations.findByName("${task.name}RuntimeOnly") ?: return@mapNotNull null
          implementation.name to runtime.name
        }.distinct()
      check(targets.isNotEmpty()) {
        "Knapshots automatic dependencies require a JVM test task and its implementation/runtime configurations. Apply a JVM or Java plugin, or disable automatic dependencies."
      }
      fun add(configuration: String, module: String) {
        project.dependencies.add(configuration, "io.github.brennanium:$module:$version")
      }
      for ((implementation, runtime) in targets) {
        add(implementation, "knapshots-junit")
        if ("snapshots" in selected) add(implementation, "knapshots-snapshots")
        if ("compiler" in selected) {
          add(implementation, "knapshots-compiler")
          config.compilerPlugin.kotlinVersion.orNull?.let { compilerVersion ->
            project.dependencies.constraints.add(runtime, "org.jetbrains.kotlin:kotlin-compiler-embeddable:$compilerVersion") {
              it.version { version -> version.strictly(compilerVersion) }
              it.because("Knapshots compiler assertions must use the selected Kotlin compiler version")
            }
          }
        }
        if ("ksp" in selected) {
          add(implementation, "knapshots-ksp")
          project.dependencies.add(runtime, project.dependencies.gradleTestKit())
        }
        if (config.editor.enabled.get()) {
          add(implementation, "knapshots-editor-junit")
          add(runtime, "knapshots-ide-runner")
        }
      }
    }
  }
}
