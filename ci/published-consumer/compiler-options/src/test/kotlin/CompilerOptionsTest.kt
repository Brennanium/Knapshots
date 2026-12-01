import dev.knapshots.testing.compiler.assertCompiler
import org.junit.jupiter.api.Test

class CompilerOptionsTest {
  @Test fun `project default is passed to the compiler plugin`() {
    assertCompiler("class Example") { warning("project = warning") }
  }

  @Test fun `an assertion overrides the project option`() {
    assertCompiler("class Example", pluginOptions = mapOf("diagnostic" to "test = warning")) {
      warning("test = warning")
    }
  }
}
