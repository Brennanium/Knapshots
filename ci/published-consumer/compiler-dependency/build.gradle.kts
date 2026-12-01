plugins {
  kotlin("jvm") version "2.4.21"
  id("io.github.brennanium.knapshots")
}

knapshots { compiler() }
dependencies {
  knapshotsCompilerPlugin(project(":compiler"))
  testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
