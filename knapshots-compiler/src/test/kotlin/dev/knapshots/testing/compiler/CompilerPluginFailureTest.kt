package dev.knapshots.testing.compiler

import java.nio.file.Files
import java.util.jar.JarFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.jetbrains.kotlin.config.KotlinCompilerVersion
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class CompilerPluginFailureTest {
  @Test fun `incompatible plugin JVM is an infrastructure failure`(@TempDir directory: Path) {
    val original = Path.of(checkNotNull(System.getProperty("knapshots.fixturePluginJar")))
    val incompatible = directory.resolve("incompatible.jar")
    JarFile(original.toFile()).use { input ->
      ZipOutputStream(Files.newOutputStream(incompatible)).use { output ->
        for (entry in input.entries().asSequence()) {
          if (entry.isDirectory) continue
          val bytes = input.getInputStream(entry).use { it.readBytes() }
          if (entry.name.endsWith(".class")) {
            bytes[6] = 0
            bytes[7] = 127
          }
          output.putNextEntry(ZipEntry(entry.name))
          output.write(bytes)
          output.closeEntry()
        }
      }
    }
    val host = EmbeddedCompilerHost(compilerArguments = listOf("-Xplugin=$incompatible"))
    val failure = assertFailsWith<IllegalStateException> {
      assertCompiler("class Example", KotlinCompilerVersion.VERSION, host) { fails() }
    }
    assertContains(failure.message.orEmpty(), "requires a newer Java runtime")
    assertContains(failure.cause?.message.orEmpty(), "UnsupportedClassVersionError")
  }
  @Test fun `broken plugin service reports an infrastructure failure`(@TempDir directory: Path) {
    val plugin = directory.resolve("broken.jar")
    ZipOutputStream(Files.newOutputStream(plugin)).use { output ->
      output.putNextEntry(ZipEntry("META-INF/services/org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar"))
      output.write("missing.DoesNotExist\n".toByteArray())
      output.closeEntry()
    }
    val host = EmbeddedCompilerHost(compilerArguments = listOf("-Xplugin=$plugin"))
    val failure = assertFailsWith<IllegalStateException> {
      assertCompiler("class Example", KotlinCompilerVersion.VERSION, host) { fails() }
    }
    assertContains(failure.message.orEmpty(), "compiler plugin failed unexpectedly")
    assertContains(failure.cause?.message.orEmpty(), "missing.DoesNotExist")
  }

}
