package dev.knapshots.testing.compiler

import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.Test

class CompilerVersionConfigurationTest {
  @Test fun `selected version must match the loaded compiler`() {
    val key = "knapshots.compiler.kotlinVersion"
    val original = System.getProperty(key)
    try {
      System.setProperty(key, "0.0.0-test")
      val failure = assertFailsWith<IllegalStateException> { assertCompiler("class Example") }
      assertContains(failure.message.orEmpty(), "selected Kotlin 0.0.0-test")
      assertContains(failure.message.orEmpty(), "test runtime loaded Kotlin")
      assertContains(failure.message.orEmpty(), "compilerPlugin.kotlinVersion")
    } finally {
      if (original == null) System.clearProperty(key) else System.setProperty(key, original)
    }
  }
}
