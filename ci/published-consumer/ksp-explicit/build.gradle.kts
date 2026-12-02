plugins { kotlin("jvm"); id("io.github.brennanium.knapshots") }
knapshots { ksp { implementation(project(":")) } }
dependencies { testImplementation(kotlin("test")); testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4") }
tasks.test { useJUnitPlatform() }
