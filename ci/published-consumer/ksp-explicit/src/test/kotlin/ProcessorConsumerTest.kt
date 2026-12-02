import dev.knapshots.testing.ksp.assertKsp
import org.junit.jupiter.api.Test

class ProcessorConsumerTest {
  @Test fun `runs the processor with its transitive runtime dependency`() {
    assertKsp("class Example") {
      generated("// FILE: kotlin/fixture/Generated.kt\npackage fixture\nobject Generated")
    }
  }
}
