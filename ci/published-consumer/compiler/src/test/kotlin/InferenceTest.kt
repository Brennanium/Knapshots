import dev.knapshots.testing.compiler.assertCompiler
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class InferenceTest {
  @Test fun `loads the current project plugin automatically`() {
    System.clearProperty("knapshots.consumer.compilerLoaded")
    assertCompiler("class Example") { succeeds() }
    assertEquals("yes", System.getProperty("knapshots.consumer.compilerLoaded"))
  }

  @Test fun `selected compiler drives versioned expectations`() {
    val expected = checkNotNull(System.getProperty("knapshots.test.expectedCompilerVersion"))
    val version = Class.forName("org.jetbrains.kotlin.config.KotlinCompilerVersion")
      .getMethod("getVersion").invoke(null) as String
    assertEquals(expected, version)
    assertCompiler("class Example") {
      default { fails() }
      versioned("2.4.20") { if (expected == "2.4.20") succeeds() else fails() }
      versioned("2.4.21") { if (expected == "2.4.21") succeeds() else fails() }
    }
  }
}
