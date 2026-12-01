import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

plugins {
  alias(libs.plugins.kotlin.jvm)
}

dependencies {
  api(project(":knapshots-editor"))
  testImplementation(project(":knapshots-editor-junit"))
  testImplementation(kotlin("test"))
  testImplementation(libs.junit.jupiter)
  testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
  systemProperty("junit.jupiter.extensions.autodetection.enabled", "true")
  useJUnitPlatform {
    if (!providers.gradleProperty("knapshots.includeIdeIntegration").isPresent) {
      excludeTags("ide-integration")
    }
  }
  systemProperty("knapshots.projectDir", rootProject.projectDir.absolutePath)
  providers.gradleProperty("knapshots.idePath").orNull?.let {
    systemProperty("knapshots.idePath", it)
  }

}

// Build a release-shaped runner only after building the IDE adapter. A separate Jar task
// avoids a cycle: buildPlugin itself needs the ordinary, unbundled runner JAR.
val releaseAdapter = providers.gradleProperty("knapshots.releaseAdapterArchive")
val requiresBundledAdapter = !project.version.toString().endsWith("-SNAPSHOT", ignoreCase = true)

// Never publish a release whose editor runner cannot launch the bundled adapter.
// Snapshot publication stays lightweight for local development.
if (requiresBundledAdapter && !releaseAdapter.isPresent) {
  tasks.withType<org.gradle.api.publish.maven.tasks.PublishToMavenRepository>().configureEach {
    doFirst { error("A release requires -Pknapshots.releaseAdapterArchive=<adapter.zip>. Build the adapter with ci/bundled-adapter-build-matrix first.") }
  }
  tasks.withType<org.gradle.api.publish.maven.tasks.PublishToMavenLocal>().configureEach {
    doFirst { error("A release requires -Pknapshots.releaseAdapterArchive=<adapter.zip>. Build the adapter with ci/bundled-adapter-build-matrix first.") }
  }
}
if (releaseAdapter.isPresent) {
  val adapterArchive = file(releaseAdapter.get())
  val bundledJar = tasks.register<Jar>("bundledEditorRunnerJar") {
    dependsOn(tasks.named("jar"))
    doFirst {
      val archive = adapterArchive
      require(archive.isFile) { "Editor adapter archive does not exist: $archive" }
      ZipFile(archive).use { zip ->
        val hasAdapter = zip.entries().asSequence()
          .filter { !it.isDirectory && it.name.contains("/lib/") && it.name.endsWith(".jar") }
          .any { jar ->
            ZipInputStream(zip.getInputStream(jar)).use { contents ->
              var entry = contents.nextEntry
              var found = false
              while (entry != null && !found) {
                if (entry.name == "META-INF/plugin.xml") {
                  found = contents.readBytes().toString(Charsets.UTF_8).contains("<id>dev.knapshots.intellij</id>")
                }
                entry = contents.nextEntry
              }
              found
            }
          }
        require(hasAdapter) { "Editor adapter archive must contain the Knapshots IDE plugin (dev.knapshots.intellij): $archive" }
      }
    }
    archiveClassifier.set("bundled-adapter")
    from(zipTree(tasks.named<Jar>("jar").flatMap { it.archiveFile }))
    from(adapterArchive) {
      into("dev/knapshots/testing/ide")
      rename { "editor-adapter.zip" }
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
  }
  afterEvaluate { extensions.configure<org.gradle.api.publish.PublishingExtension> {
    publications.named<org.gradle.api.publish.maven.MavenPublication>("library") {
      val original = artifacts.single { it.extension == "jar" && it.classifier == null }
      artifacts.remove(original)
      artifact(bundledJar) { classifier = null }
    }
  } }
  tasks.withType<org.gradle.api.publish.tasks.GenerateModuleMetadata>().configureEach { enabled = false }
}
