package dev.knapshots.testing.compiler

import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test

class CompilerPluginOptionsTest {
  @Test fun `per-test options override project defaults and preserve values`() {
    val keys = listOf("knapshots.compiler.pluginJar", "knapshots.compiler.pluginId", "knapshots.compiler.pluginOption.diagnostic", "knapshots.compiler.firOption")
    val original = keys.associateWith(System::getProperty)
    val thread = Thread.currentThread()
    val originalLoader = thread.contextClassLoader
    thread.contextClassLoader = object : ClassLoader(originalLoader) {
      override fun getResources(name: String): java.util.Enumeration<java.net.URL> =
        if (name == "META-INF/services/dev.knapshots.testing.compiler.CompilerHostProvider") java.util.Collections.emptyEnumeration()
        else super.getResources(name)
    }
    try {
      System.setProperty(keys[0], checkNotNull(System.getProperty("knapshots.fixturePluginJar")))
      System.setProperty(keys[1], "dev.knapshots.fixture")
      System.setProperty(keys[2], "project = warning")
      assertCompiler("class Example") { warning("project = warning") }
      assertCompiler("class Example", pluginOptions = mapOf("diagnostic" to "test = warning")) { warning("test = warning") }
      val invalidName = assertFailsWith<IllegalArgumentException> {
        assertCompiler("class Example", pluginOptions = mapOf("invalid=name" to "value")) { succeeds() }
      }
      assertContains(invalidName.message.orEmpty(), "Invalid compiler plugin option name")
      System.setProperty(keys[3], "fir")
      val duplicate = assertFailsWith<IllegalArgumentException> {
        assertCompiler("class Example", record = dev.knapshots.testing.snapshot.SnapshotRecording.NONE,
          pluginOptions = mapOf("fir" to "manual")) { fir("unused") }
      }
      assertContains(duplicate.message.orEmpty(), "reserved for the FIR capture")
      System.clearProperty(keys[3])
      System.clearProperty(keys[1])
      val failure = assertFailsWith<IllegalArgumentException> { assertCompiler("class Example") { succeeds() } }
      assertContains(failure.message.orEmpty(), "Configure the compiler plugin ID")
    } finally {
      original.forEach { (key, value) -> if (value == null) System.clearProperty(key) else System.setProperty(key, value) }
      thread.contextClassLoader = originalLoader
    }
  }
  @Test fun `custom compiler host cannot silently ignore plugin options`() {
    val failure = assertFailsWith<IllegalArgumentException> {
      assertCompiler("class Example", pluginOptions = mapOf("feature" to "enabled")) { succeeds() }
    }
    assertContains(failure.message.orEmpty(), "configure options in your custom CompilerHostProvider")
  }

}
