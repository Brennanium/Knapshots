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
      val implementation = project.configurations.findByName("testImplementation")
        ?: throw IllegalStateException("Knapshots automatic dependencies require a testImplementation configuration. Apply a JVM or Java plugin, or disable automatic dependencies.")
      fun add(configuration: String, module: String) {
        project.dependencies.add(configuration, "io.github.brennanium:$module:$version")
      }
      add(implementation.name, "knapshots-junit")
      if ("snapshots" in selected) add(implementation.name, "knapshots-snapshots")
      if ("compiler" in selected) add(implementation.name, "knapshots-compiler")
      if ("ksp" in selected) {
        add(implementation.name, "knapshots-ksp")
        project.dependencies.add("testRuntimeOnly", project.dependencies.gradleTestKit())
      }
      if (config.editor.enabled.get()) {
        add(implementation.name, "knapshots-editor-junit")
        add("testRuntimeOnly", "knapshots-ide-runner")
      }
    }
  }
}
