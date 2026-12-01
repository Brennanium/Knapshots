import java.util.zip.ZipFile

plugins {
  alias(libs.plugins.kotlin.jvm) apply false
  id("org.jetbrains.dokka") version "2.2.0"
}

group = "io.github.brennanium"
version = providers.gradleProperty("VERSION_NAME").orElse("0.1.0-SNAPSHOT").get()

allprojects {
  group = rootProject.group
  version = rootProject.version
  // Self-tests should never rewrite the repository unless a test opts into recording explicitly.
  val selfTestRecording = providers.gradleProperty("knapshots.recording").orElse("none")
  tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    systemProperty("knapshots.compiler.record", selfTestRecording.get())
    systemProperty("knapshots.ksp.record", selfTestRecording.get())
    systemProperty("knapshots.editor.record", selfTestRecording.get())
  }
  // The launched IDE fixture runs Gradle from inside an already-running test JVM. Give that
  // nested invocation its own outputs so it cannot replace JARs on the outer test classpath.
  providers.gradleProperty("knapshots.isolatedBuildRoot").orNull?.let { isolatedRoot ->
    val relative = if (path == ":") "root" else path.removePrefix(":").replace(':', '/')
    layout.buildDirectory.set(rootProject.file(isolatedRoot).resolve(relative))
  }
}

// Local repositories support consumer checks and an offline signed release bundle.
// No task uploads to Maven Central.
val releaseSigning = providers.gradleProperty("knapshots.releaseSigning").map(String::toBoolean).orElse(false)
val centralStaging = providers.gradleProperty("knapshots.centralStaging")
  .map { layout.projectDirectory.dir(it) }.orElse(layout.buildDirectory.dir("central-staging"))
val publicModules = setOf(
  "knapshots-snapshots", "knapshots-junit", "knapshots-compiler", "knapshots-compiler-gradle", "knapshots-bytecode",
  "knapshots-ksp", "knapshots-editor", "knapshots-editor-junit", "knapshots-ide-runner",
  "knapshots-compatibility", "knapshots-gradle-plugin",
)
subprojects {
  if (name in publicModules) {
    pluginManager.apply("maven-publish")
    pluginManager.apply("org.jetbrains.dokka")
    if (releaseSigning.get()) pluginManager.apply("signing")
    val documentationJar = tasks.register<Jar>("dokkaJavadocJar") {
      archiveClassifier.set("javadoc")
      dependsOn(rootProject.tasks.named("dokkaGeneratePublicationHtml"))
      from(rootProject.layout.buildDirectory.dir("docs/api")) {
        include("${project.name}/**", "images/**", "scripts/**", "styles/**", "ui-kit/**")
      }
    }
    extensions.configure<org.gradle.api.publish.PublishingExtension> {
      repositories {
        if (releaseSigning.get()) maven {
          name = "centralStaging"
          url = centralStaging.get().asFile.toURI()
        }
        maven {
          name = "consumerVerification"
          url = rootProject.layout.buildDirectory.dir("consumer-repository").get().asFile.toURI()
        }
      }
      project.pluginManager.withPlugin("java") {
        project.extensions.configure<org.gradle.api.plugins.JavaPluginExtension> { withSourcesJar() }
        if (project.name != "knapshots-gradle-plugin") {
          publications.create<org.gradle.api.publish.maven.MavenPublication>("library") {
            from(components["java"])
          }
        }
      }
      publications.withType<org.gradle.api.publish.maven.MavenPublication>().configureEach {
        if (name == "library" || name == "pluginMaven") artifact(documentationJar)
        pom {
          name.set(project.name)
          description.set("Kotlin snapshot, compiler plugin, and editor testing tools")
          url.set("https://github.com/Brennanium/Knapshots")
          licenses { license { name.set("MIT License"); url.set("https://opensource.org/license/mit") } }
          developers { developer { id.set("Brennanium"); name.set("Brennanium"); url.set("https://github.com/Brennanium") } }
          scm {
            url.set("https://github.com/Brennanium/Knapshots")
            connection.set("scm:git:https://github.com/Brennanium/Knapshots.git")
            developerConnection.set("scm:git:ssh://git@github.com/Brennanium/Knapshots.git")
          }
        }
      }
    }
    // Kotlin and Java both contribute a sources archive to this JVM component. Keep the
    // Java sources variant, which already includes Kotlin sources, so two tasks never
    // write different archives to the same published filename.
    afterEvaluate {
      configurations.findByName("sourcesElements")?.outgoing?.artifacts?.removeIf { artifact ->
        artifact.buildDependencies.getDependencies(null).any { it.name == "kotlinSourcesJar" }
      }
    }
    if (releaseSigning.get()) {
      val publications = extensions.getByType<org.gradle.api.publish.PublishingExtension>().publications
      extensions.configure<org.gradle.plugins.signing.SigningExtension> {
        val key = providers.gradleProperty("signingInMemoryKey").orNull
          ?: error("Provide signingInMemoryKey when knapshots.releaseSigning is enabled.")
        val password = providers.gradleProperty("signingInMemoryKeyPassword").orNull.orEmpty()
        useInMemoryPgpKeys(key, password)
        sign(publications)
      }
      tasks.withType<org.gradle.api.publish.maven.tasks.PublishToMavenRepository>().configureEach {
        if (name.endsWith("ToCentralStagingRepository")) dependsOn(rootProject.tasks.named("checkCentralStagingEmpty"))
      }
    }
  }
}

val checkCentralStagingEmpty = tasks.register("checkCentralStagingEmpty") {
  val adapter = providers.gradleProperty("knapshots.releaseAdapterArchive")
  val version = project.version.toString()
  doLast {
    check(!version.endsWith("-SNAPSHOT", true)) { "A Central bundle requires a release version." }
    check(adapter.orNull?.let { file(it).isFile } == true) {
      "Provide an existing -Pknapshots.releaseAdapterArchive before signing release artifacts."
    }
    val directory = centralStaging.get().asFile
    check(!directory.exists() || directory.walkTopDown().none { it.isFile }) {
      "Central staging directory must be empty: $directory. Choose a fresh directory with -Pknapshots.centralStaging."
    }
  }
}

tasks.register<Zip>("assembleCentralBundle") {
  group = "publishing"
  description = "Builds a signed Maven Central bundle locally; it does not upload."
  val signingEnabled = releaseSigning.get()
  if (signingEnabled) dependsOn(publicModules.map { ":$it:publishAllPublicationsToCentralStagingRepository" })
  val releaseVersion = project.version.toString()
  val modules = publicModules.sorted()
  val staging = centralStaging
  doFirst {
    check(signingEnabled) { "Enable -Pknapshots.releaseSigning=true and provide an in-memory signing key." }
    check(!releaseVersion.endsWith("-SNAPSHOT", true)) { "A Central bundle requires a release version." }
    val root = staging.get().asFile
    modules.forEach { module ->
      val directory = root.resolve("io/github/brennanium/$module/$releaseVersion")
      val base = "$module-$releaseVersion"
      listOf("$base.pom", "$base.jar", "$base-sources.jar", "$base-javadoc.jar").forEach { file ->
        listOf(file, "$file.asc", "$file.md5", "$file.sha1").forEach { name ->
          check(directory.resolve(name).isFile) { "Missing Central bundle file: ${directory.resolve(name)}" }
        }
      }
    }
    root.walkTopDown().filter { it.isFile && (it.name.endsWith(".pom") || it.name.endsWith(".jar") || it.name.endsWith(".module")) }.forEach { file ->
      check(file.parentFile.resolve("${file.name}.asc").isFile) { "Missing signature: $file" }
    }
  }
  archiveFileName.set("knapshots-$releaseVersion-central-bundle.zip")
  destinationDirectory.set(layout.buildDirectory.dir("central-bundle"))
  from(staging) {
    exclude("**/maven-metadata*", "**/*.asc.md5", "**/*.asc.sha1", "**/*.asc.sha256", "**/*.asc.sha512")
  }
}

val documentationVersion = providers.gradleProperty("documentationVersion")
  .orElse(providers.gradleProperty("VERSION_NAME").filter { !it.endsWith("-SNAPSHOT", ignoreCase = true) })
  .orElse("main")
val docsPython = providers.gradleProperty("docsPython").orElse("python3")
val docsSiteDirectory = layout.buildDirectory.dir("docs/site")

dokka {
  dokkaPublications.html {
    moduleName.set("Knapshots")
    moduleVersion.set(documentationVersion)
    outputDirectory.set(layout.buildDirectory.dir("docs/api"))
    suppressInheritedMembers.set(true)
    suppressObviousFunctions.set(true)
  }
}

dependencies {
  listOf("knapshots-snapshots", "knapshots-junit", "knapshots-compiler", "knapshots-compiler-gradle", "knapshots-bytecode", "knapshots-ksp", "knapshots-editor", "knapshots-editor-junit", "knapshots-ide-runner", "knapshots-compatibility", "knapshots-gradle-plugin").forEach {
    dokka(project(":$it"))
  }
}

val mkdocsBuild = tasks.register<Exec>("mkdocsBuild") {
  group = "documentation"
  description = "Builds the Knapshots guides."
  workingDir = rootDir
  inputs.file("mkdocs.yml")
  inputs.dir("docs")
  outputs.dir(docsSiteDirectory)
  commandLine(docsPython.get(), "-m", "mkdocs", "build", "--strict", "--config-file", "mkdocs.yml", "--site-dir", docsSiteDirectory.get().asFile.absolutePath)
}

val copyDokkaApi = tasks.register<Sync>("copyDokkaApi") {
  dependsOn(mkdocsBuild, tasks.named("dokkaGenerate"))
  from(layout.buildDirectory.dir("docs/api"))
  into(docsSiteDirectory.map { it.dir("api") })
}

tasks.register<Exec>("docsBuild") {
  group = "documentation"
  description = "Builds the Knapshots guides and API reference."
  dependsOn(copyDokkaApi)
  workingDir = rootDir
  commandLine(docsPython.get(), "scripts/finalize-doc-site.py", docsSiteDirectory.get().asFile.absolutePath)
}

tasks.register<Exec>("docsServe") {
  group = "documentation"
  description = "Builds and serves the complete documentation site."
  dependsOn("docsBuild")
  commandLine(docsPython.get(), "-m", "http.server", "8000", "--directory", docsSiteDirectory.get().asFile.absolutePath)
}


/** Check the local publication contents without contacting a remote repository. */
tasks.register("verifyLocalReleaseArtifacts") {
  group = "verification"
  description = "Checks locally published POMs, source JARs, and Dokka documentation JARs."
  dependsOn(publicModules.map { ":$it:publishAllPublicationsToConsumerVerificationRepository" })
  val repository = layout.buildDirectory.dir("consumer-repository")
  val releaseVersion = project.version.toString()
  val modules = publicModules.sorted()
  doLast {
    modules.forEach { module ->
      val directory = repository.get().dir("io/github/brennanium/$module/$releaseVersion").asFile
      val base = "$module-$releaseVersion"
      listOf("$base.jar", "$base-sources.jar", "$base-javadoc.jar", "$base.pom").forEach { name ->
        check(directory.resolve(name).isFile) { "Missing local publication artifact: ${directory.resolve(name)}" }
      }
      ZipFile(directory.resolve("$base-javadoc.jar")).use { jar ->
        check(jar.entries().asSequence().any { it.name.startsWith("$module/") && it.name.endsWith(".html") }) {
          "$module documentation JAR has no module API pages."
        }
      }
      val pom = directory.resolve("$base.pom").readText()
      check("<developers>" in pom && "<licenses>" in pom && "<scm>" in pom) { "$module POM is missing required metadata." }
    }
    logger.lifecycle("Verified ${modules.size} local module publications, including sources, documentation, and POM metadata.")
  }
}

/** Verify the artifacts and plugin marker from a separate, non-composite build. */
tasks.register<Exec>("verifyPublishedConsumer") {
  group = "verification"
  description = "Publishes locally and runs an independent Maven consumer."
  dependsOn(publicModules.map { ":$it:publishAllPublicationsToConsumerVerificationRepository" })
  dependsOn(":knapshots-test-compiler-plugin:jar")
  val consumerRepository = layout.buildDirectory.dir("consumer-repository")
  val compilerJar = project(":knapshots-test-compiler-plugin").layout.buildDirectory.file("libs/knapshots-test-compiler-plugin-${project.version}.jar")
  environment("KNAPSHOTS_REPOSITORY", consumerRepository.get().asFile.absolutePath)
  environment("KNAPSHOTS_FIXTURE_COMPILER", compilerJar.get().asFile.absolutePath)
  val suppliedAdapter = providers.gradleProperty("knapshots.releaseAdapterArchive").orNull?.let(::file)
  val publishedVersion = project.version.toString()
  doFirst {
    suppliedAdapter?.let { adapter ->
      val runner = consumerRepository.get().file("io/github/brennanium/knapshots-ide-runner/$publishedVersion/knapshots-ide-runner-$publishedVersion.jar").asFile
      ZipFile(runner).use { jar ->
        val entry = requireNotNull(jar.getEntry("dev/knapshots/testing/ide/editor-adapter.zip")) { "Published runner does not contain the editor adapter." }
        require(jar.getInputStream(entry).use { it.readBytes() }.contentEquals(adapter.readBytes())) {
          "Published runner does not contain the supplied editor adapter."
        }
      }
    }
  }
  val wrapper = if (System.getProperty("os.name").startsWith("Windows")) "gradlew.bat" else "./gradlew"
  workingDir = rootDir
  commandLine(wrapper, "-p", "ci/published-consumer", "test", ":multiplatform:jvmTest", "-PknapshotsVersion=${project.version}", "--refresh-dependencies", "--no-daemon")
}


/** Exercise the published compiler host on a different supported Kotlin version. */
tasks.register<Exec>("verifyPublishedCompilerVersionOverride") {
  group = "verification"
  description = "Runs published compiler assertions with Kotlin 2.4.20."
  dependsOn(publicModules.map { ":$it:publishAllPublicationsToConsumerVerificationRepository" })
  dependsOn(":knapshots-test-compiler-plugin:jar")
  mustRunAfter("verifyPublishedConsumer")
  environment("KNAPSHOTS_REPOSITORY", layout.buildDirectory.dir("consumer-repository").get().asFile.absolutePath)
  environment("KNAPSHOTS_FIXTURE_COMPILER", project(":knapshots-test-compiler-plugin").layout.buildDirectory.file("libs/knapshots-test-compiler-plugin-${project.version}.jar").get().asFile.absolutePath)
  val wrapper = if (System.getProperty("os.name").startsWith("Windows")) "gradlew.bat" else "./gradlew"
  workingDir = rootDir
  commandLine(wrapper, "-p", "ci/published-consumer", ":compiler:test", "-PknapshotsVersion=${project.version}", "-Pknapshots.compilerVersionUnderTest=2.4.20", "--no-daemon")
}

/** Verify the default matrix runner against actual Kotlin versions in a published consumer. */
tasks.register<Exec>("verifyPublishedCompilerCompatibility") {
  group = "verification"
  description = "Runs the published compatibility task with Kotlin 2.4.20 and 2.4.21."
  dependsOn(publicModules.map { ":$it:publishAllPublicationsToConsumerVerificationRepository" })
  dependsOn(":knapshots-test-compiler-plugin:jar")
  mustRunAfter("verifyPublishedConsumer", "verifyPublishedCompilerVersionOverride")
  environment("KNAPSHOTS_REPOSITORY", layout.buildDirectory.dir("consumer-repository").get().asFile.absolutePath)
  environment("KNAPSHOTS_FIXTURE_COMPILER", project(":knapshots-test-compiler-plugin").layout.buildDirectory.file("libs/knapshots-test-compiler-plugin-${project.version}.jar").get().asFile.absolutePath)
  val wrapper = if (System.getProperty("os.name").startsWith("Windows")) "gradlew.bat" else "./gradlew"
  workingDir = rootDir
  commandLine(wrapper, "-p", "ci/published-consumer", ":compiler:compilerCompatibility", "--kotlin-version", "2.4.20,2.4.21", "--platform", "jvm", "-PknapshotsVersion=${project.version}", "--no-daemon")
}

/** Exercise the same consumer with stable, release-shaped coordinates. */
tasks.register<Exec>("verifyReleaseConsumer") {
  group = "verification"
  description = "Tests an unpublished local 0.1.0 release as a normal Maven consumer."
  val wrapper = if (System.getProperty("os.name").startsWith("Windows")) "gradlew.bat" else "./gradlew"
  workingDir = rootDir
  commandLine(wrapper, "verifyLocalReleaseArtifacts", "verifyPublishedConsumer", "verifyPublishedCompilerVersionOverride", "verifyPublishedCompilerCompatibility", "-PVERSION_NAME=0.1.0", "--no-daemon")
  providers.gradleProperty("knapshots.releaseAdapterArchive").orNull?.let {
    args("-Pknapshots.releaseAdapterArchive=$it")
  }
}
