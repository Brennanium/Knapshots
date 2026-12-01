import dev.knapshots.testing.snapshot.SnapshotRecording

plugins {
  kotlin("jvm")
  id("io.github.brennanium.knapshots")
}

knapshots {
  recording.set(SnapshotRecording.NONE)
}

dependencies {
  testImplementation(kotlin("test"))
  testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}
tasks.test { useJUnitPlatform() }
