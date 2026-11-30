plugins {
  kotlin("jvm") version "2.4.21"
  id("io.github.brennanium.knapshots")
}
fun env(name: String): String = requireNotNull(System.getenv(name)) { "Set $name for the bundled adapter consumer." }
val kpathsVersion = providers.gradleProperty("kpathsVersion").orElse("0.1.0").get()
knapshots {
  wrapperRoot.set(file(env("KNAPSHOTS_WRAPPER_ROOT")))
  repository.set(file(env("KPATHS_REPOSITORY")))
  editor {
    gradlePlugin {
      id.set(providers.environmentVariable("KPATHS_GRADLE_PLUGIN_ID").orElse("dev.kpaths.compiler"))
      version.set(kpathsVersion)
    }
    idePlugin { kefs {
      version.set(env("KNAPSHOTS_KEFS_VERSION"))
      idePlugin.set("io.github.brennanium:kpaths-compiler-plugin-jvm")
      repository.set(file(env("KPATHS_KEFS_REPOSITORY")))
    } }
  }
}
dependencies {
  testImplementation("io.github.brennanium:kpaths-core-jvm:$kpathsVersion")
  testImplementation("io.github.brennanium:kpaths-annotations-jvm:$kpathsVersion")
  testImplementation(kotlin("test")); testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}
tasks.test {
  useJUnitPlatform()
  systemProperty("knapshots.editor.preflightGradle", "true")
  systemProperty("knapshots.editor.temporaryParent", layout.buildDirectory.dir("editor-inspections").get().asFile.absolutePath)
  systemProperty("knapshots.editor.reportDirectory", layout.buildDirectory.dir("reports/editor-inspections").get().asFile.absolutePath)
}
