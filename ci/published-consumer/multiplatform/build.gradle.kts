plugins {
  kotlin("multiplatform")
  id("io.github.brennanium.knapshots")
}
kotlin {
  jvm()
  sourceSets {
    jvmMain {
      dependencies { compileOnly("com.google.devtools.ksp:symbol-processing-api:2.3.12") }
    }
    jvmTest.dependencies {
      implementation(kotlin("test"))
      implementation("org.junit.jupiter:junit-jupiter:5.13.4")
      runtimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
    }
  }
}
knapshots { ksp() }
tasks.named<Test>("jvmTest") { useJUnitPlatform() }
