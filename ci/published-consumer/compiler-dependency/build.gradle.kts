plugins {
  kotlin("jvm")
  id("io.github.brennanium.knapshots")
}

knapshots { compiler() }
dependencies {
  testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }

knapshots { compilerPlugin { implementation(project(":compiler")) } }
