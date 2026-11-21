plugins { alias(libs.plugins.kotlin.jvm) }

dependencies {
  api(project(":knapshots-snapshots"))
  api(libs.junit.jupiter)
  testImplementation(kotlin("test"))
  testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }
