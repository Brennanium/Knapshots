import dev.knapshots.testing.ksp.assertKsp
import org.junit.jupiter.api.Test

class ProcessorTest {
  @Test fun runs() {
    assertKsp("class Example") { succeeds(); generated("// FILE: kotlin/fixture/Generated.kt\npackage fixture\nobject Generated") }
  }
}
