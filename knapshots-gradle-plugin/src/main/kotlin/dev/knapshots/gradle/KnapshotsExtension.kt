package dev.knapshots.gradle

import dev.knapshots.testing.snapshot.SnapshotRecording
import org.gradle.api.Action
import org.gradle.api.model.ObjectFactory
import javax.inject.Inject
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.tasks.Classpath
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.process.CommandLineArgumentProvider

/** The Gradle plugin under test. */
public abstract class TargetPlugin {
  public abstract val id: Property<String>
  public abstract val version: Property<String>
}

/** Optional Kotlin External FIR Support configuration. */
public abstract class KefsConfiguration {
  /** Maven group and artifact of the IDE plugin loaded by KEFS. */
  public abstract val idePlugin: Property<String>
  public abstract val repository: DirectoryProperty
  /** HTTP(S) Maven repository containing the IDE plugin, as an alternative to a local directory. */
  public abstract val repositoryUrl: Property<String>
  public abstract val archive: RegularFileProperty
  public abstract val version: Property<String>
  public abstract val enabled: Property<Boolean>
}

/** Compiler plugin under test and its optional output capture options. */
public abstract class CompilerPluginConfiguration {
  public abstract val id: Property<String>
  public abstract val artifact: RegularFileProperty
  internal lateinit var addImplementation: (Any) -> Unit
  /** Select a compiler plugin dependency when automatic discovery is not appropriate. */
  public fun implementation(notation: Any) { addImplementation(notation) }
  public abstract val firOption: Property<String>
  public abstract val irOption: Property<String>
  /** Default options passed to the configured compiler plugin. */
  public abstract val options: MapProperty<String, String>
  public fun option(name: String, value: String) { options.put(name, value) }
  /** Kotlin compiler version used by compiler assertions; defaults to the applied Kotlin plugin. */
  public abstract val kotlinVersion: Property<String>
}

/** The processor under test and the KSP version used by temporary test projects. */
public abstract class KspConfiguration {
  internal lateinit var addImplementation: (Any) -> Unit
  /** Select the processor and its runtime dependencies when discovery is not appropriate. */
  public fun implementation(notation: Any) { addImplementation(notation) }
  public abstract val version: Property<String>
  public abstract val processorClasspath: ConfigurableFileCollection
}

/** IDE-side integration; additional delivery mechanisms can be added alongside KEFS. */
public abstract class IdePluginConfiguration @Inject constructor(objects: ObjectFactory) {
  public val kefs: KefsConfiguration = objects.newInstance(KefsConfiguration::class.java)
  public fun kefs(action: Action<KefsConfiguration>) { kefs.enabled.convention(true); action.execute(kefs) }
}

/** Settings for the optional editor-testing workflow. */
public class EditorFeatureConfiguration internal constructor(
  objects: ObjectFactory,
  public val gradlePlugin: TargetPlugin,
  public val idePlugin: IdePluginConfiguration,
) {
  public val enabled: Property<Boolean> = objects.property(Boolean::class.java).convention(false)
  public fun gradlePlugin(action: Action<TargetPlugin>) { action.execute(gradlePlugin) }
  public fun idePlugin(action: Action<IdePluginConfiguration>) { action.execute(idePlugin) }
}

/** Project-wide settings for testing a Kotlin compiler plugin. */
public abstract class KnapshotsExtension @Inject constructor(objects: ObjectFactory) {
  public val gradlePlugin: TargetPlugin = objects.newInstance(TargetPlugin::class.java)
  public val ksp: KspConfiguration = objects.newInstance(KspConfiguration::class.java)
  public fun ksp(action: Action<KspConfiguration>) { selectedFeatures.add("ksp"); action.execute(ksp) }
  public fun ksp() { selectedFeatures.add("ksp") }
  public fun snapshots() { selectedFeatures.add("snapshots") }
  public fun compiler() { selectedFeatures.add("compiler") }
  internal val selectedFeatures: MutableSet<String> = linkedSetOf()
  public val compilerPlugin: CompilerPluginConfiguration = objects.newInstance(CompilerPluginConfiguration::class.java)
  public fun compilerPlugin(action: Action<CompilerPluginConfiguration>) { action.execute(compilerPlugin) }
  public val idePlugin: IdePluginConfiguration = objects.newInstance(IdePluginConfiguration::class.java)
  public fun gradlePlugin(action: Action<TargetPlugin>) { action.execute(gradlePlugin) }
  public fun idePlugin(action: Action<IdePluginConfiguration>) { action.execute(idePlugin) }
  public val editor: EditorFeatureConfiguration = EditorFeatureConfiguration(objects, gradlePlugin, idePlugin)
  public fun editor(action: Action<EditorFeatureConfiguration>) { editor.enabled.set(true); action.execute(editor) }
  public abstract val automaticallyAddDependencies: Property<Boolean>
  public abstract val runnerRoot: DirectoryProperty
  public abstract val wrapperRoot: DirectoryProperty
  public abstract val adapterArchive: RegularFileProperty
  public abstract val idePath: DirectoryProperty
  public abstract val repository: DirectoryProperty
  public abstract val kotlinVersion: Property<String>
  public abstract val dependencies: ListProperty<String>
  /** Default inline snapshot recording mode: none, missing, failed, or all. */
  public abstract val recording: Property<SnapshotRecording>
  /** Record a compiler-version override rather than replacing the shared snapshot. */
  public abstract val recordCompilerVersion: Property<Boolean>
}

internal class EditorProjectArguments(
  config: KnapshotsExtension,
  @get:Classpath val testClasspath: FileCollection,
  @get:Classpath val recorderClasspath: FileCollection,
  @get:Classpath val kspProcessorClasspath: FileCollection,
) : CommandLineArgumentProvider {
  // Keep only Gradle providers, not the decorated extension or its owning project.
  @get:Internal val editorValues = mapOf(
    "record" to config.recording.map { it.name.lowercase(java.util.Locale.ROOT) },
    "runnerRoot" to config.runnerRoot.map { it.asFile.absolutePath },
    "wrapperRoot" to config.wrapperRoot.map { it.asFile.absolutePath },
    "adapterArchive" to config.adapterArchive.map { it.asFile.absolutePath },
    "kefsArchive" to config.idePlugin.kefs.archive.map { it.asFile.absolutePath },
    "idePath" to config.idePath.map { it.asFile.absolutePath },
    "repository" to config.repository.map { it.asFile.absolutePath },
    "kefsRepository" to config.idePlugin.kefs.repository.map { it.asFile.absolutePath },
    "kefsRepositoryUrl" to config.idePlugin.kefs.repositoryUrl,
    "kotlinVersion" to config.kotlinVersion,
    "pluginId" to config.gradlePlugin.id,
    "pluginVersion" to config.gradlePlugin.version,
    "dependencies" to config.dependencies.map { it.joinToString(";") },
    "kefsVersion" to config.idePlugin.kefs.version,
    "kefsCoordinate" to config.idePlugin.kefs.idePlugin,
    "kefsEnabled" to config.idePlugin.kefs.enabled.map { it.toString() },
  )
  @get:InputFile @get:Optional @get:PathSensitive(PathSensitivity.NONE)
  val compilerPluginFile = config.compilerPlugin.artifact
  @get:Internal val compilerValues = mapOf(
    "pluginJar" to config.compilerPlugin.artifact.map { it.asFile.absolutePath },
    "kotlinVersion" to config.compilerPlugin.kotlinVersion,
    "pluginId" to config.compilerPlugin.id,
    "firOption" to config.compilerPlugin.firOption,
    "irOption" to config.compilerPlugin.irOption,
    "record" to config.recording.map { it.name.lowercase(java.util.Locale.ROOT) },
    "recordVersion" to config.recordCompilerVersion.map { it.toString() },
  )
  @get:Input val compilerOptions = config.compilerPlugin.options
  @get:Internal val kspValues = mapOf(
    "record" to config.recording.map { it.name.lowercase(java.util.Locale.ROOT) },
    "recordVersion" to config.recordCompilerVersion.map { it.toString() },
    "version" to config.ksp.version,
    "kotlinVersion" to config.kotlinVersion,
  )
  @get:Input val configurationArguments: List<String> get() =
    arguments("editor", editorValues) + arguments("compiler", compilerValues) + arguments("ksp", kspValues) +
      compilerOptions.getOrElse(emptyMap()).toSortedMap().map { (name, value) ->
        require(name.isNotBlank() && '=' !in name && name.none(Char::isWhitespace)) { "Invalid compiler plugin option name '$name'." }
        "-Dknapshots.compiler.pluginOption.$name=$value"
      }

  private fun arguments(prefix: String, values: Map<String, org.gradle.api.provider.Provider<String>>): List<String> =
    values.mapNotNull { (key, provider) -> provider.orNull?.let { "-Dknapshots.$prefix.$key=$it" } }

  override fun asArguments(): List<String> {
    val classpath = testClasspath.files.filter { it.exists() }.joinToString(java.io.File.pathSeparator) { it.absolutePath }
    val classpathArgs = if (classpath.isEmpty()) emptyList() else listOf(
      "-Dknapshots.editor.classpath=$classpath", "-Dknapshots.compiler.classpath=$classpath",
    )
    val kspArgs = if (kspProcessorClasspath.files.isEmpty()) emptyList() else listOf(
      "-Dknapshots.ksp.processorClasspath=" + kspProcessorClasspath.asPath,
      "-Dknapshots.ksp.classpath=$classpath",
    )
    val recorderArgs = if (recorderClasspath.files.isNotEmpty()) listOf(
      "-Dknapshots.editor.recorderClasspath=" + recorderClasspath.files.joinToString(java.io.File.pathSeparator) { it.absolutePath },
    ) else emptyList()
    return configurationArguments + classpathArgs + recorderArgs + kspArgs
  }
}
