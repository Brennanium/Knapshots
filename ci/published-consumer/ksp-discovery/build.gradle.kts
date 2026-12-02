plugins { kotlin("jvm"); id("io.github.brennanium.knapshots") }
knapshots { ksp() }
dependencies { testImplementation(kotlin("test")); testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.13.4") }
tasks.test { useJUnitPlatform() }
