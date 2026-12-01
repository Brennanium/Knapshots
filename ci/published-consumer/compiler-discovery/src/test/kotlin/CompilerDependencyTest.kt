import dev.knapshots.testing.compiler.assertCompiler
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class CompilerDependencyTest {
  @Test fun `loads a compiler from a project dependency`() {
    System.clearProperty("knapshots.consumer.compilerLoaded")
    assertCompiler("class Example") { succeeds() }
    assertEquals("yes", System.getProperty("knapshots.consumer.compilerLoaded"))
  }
}
