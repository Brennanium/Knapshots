plugins {
  kotlin("jvm") version "2.4.21"
  id("io.github.brennanium.knapshots")
}
knapshots {
  compiler()
  compilerPlugin {
    artifact.set(file(requireNotNull(System.getenv("KNAPSHOTS_FIXTURE_COMPILER"))))
    id.set("dev.knapshots.fixture")
    option("diagnostic", "project = warning")
  }
}
dependencies { testImplementation(kotlin("test")) }
tasks.test { useJUnitPlatform() }
