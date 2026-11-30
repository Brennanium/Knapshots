import dev.knapshots.testing.compiler.EmbeddedCompilerHost
import dev.knapshots.testing.compiler.assertCompiler
import dev.knapshots.testing.ksp.KspHost
import dev.knapshots.testing.ksp.KspResult
import dev.knapshots.testing.ksp.assertKsp
import dev.knapshots.testing.snapshot.assertSnapshot
import dev.knapshots.testing.snapshot.textSnapshotting
import org.junit.jupiter.api.Test

class StableConsumerTest {
  @Test fun `uses versioned dependencies from Maven`() {
    assertSnapshot("Hello, Ada!", "Hello, Ada!", textSnapshotting)
    assertCompiler("class Example", "2.4.21", EmbeddedCompilerHost()) { succeeds() }
    assertKsp("class Example", host = KspHost { KspResult(true, emptyMap()) }) {
      generated("")
      diagnostics("")
    }
  }
}
