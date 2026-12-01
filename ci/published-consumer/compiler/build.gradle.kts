plugins {
  kotlin("jvm") version "2.4.21"
  id("io.github.brennanium.knapshots")
}
val testedCompilerVersion = providers.gradleProperty("knapshots.compilerVersionUnderTest").orElse("2.4.21")
knapshots {
  compiler()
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
  systemProperty("knapshots.test.expectedCompilerVersion", testedCompilerVersion.get())
}
