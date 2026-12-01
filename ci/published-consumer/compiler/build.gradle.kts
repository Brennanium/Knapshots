plugins {
  kotlin("jvm")
  id("io.github.brennanium.knapshots")
}
knapshots {
  compiler()
  wrapperRoot.set(layout.projectDirectory.dir("../../.."))
  providers.gradleProperty("knapshots.compilerVersionUnderTest").orNull?.let { compilerPlugin.kotlinVersion.set(it) }
}

dependencies {
  compileOnly("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.4.21")
  testImplementation(kotlin("test"))
  testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
  testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4")
}
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileKotlin") {
  compilerOptions.freeCompilerArgs.add("-opt-in=org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi")
}
tasks.test {
  useJUnitPlatform()
}
