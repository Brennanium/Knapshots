package dev.knapshots.testing.junit

import dev.knapshots.testing.snapshot.SnapshotRecording
import dev.knapshots.testing.snapshot.currentSnapshotRecording
import dev.knapshots.testing.snapshot.withSnapshotRecording
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@RecordSnapshots(SnapshotRecording.MISSING)
class RecordSnapshotsTest {
  @BeforeEach fun setupUsesRecordingScope() { assertNotNull(currentSnapshotRecording()) }
  @AfterEach fun teardownUsesRecordingScope() { assertNotNull(currentSnapshotRecording()) }

  @Test fun `class setting is applied`() { assertEquals(SnapshotRecording.MISSING, currentSnapshotRecording()) }

  @Test @RecordSnapshots(SnapshotRecording.FAILED)
  fun `method setting overrides class`() { assertEquals(SnapshotRecording.FAILED, currentSnapshotRecording()) }

  @ParameterizedTest @ValueSource(ints = [1, 2]) @RecordSnapshots(SnapshotRecording.ALL)
  fun `test templates use method setting`(value: Int) {
    assertEquals(SnapshotRecording.ALL, currentSnapshotRecording())
    assertEquals(true, value > 0)
  }

  @Test fun `nested scopes restore after failure and remain thread confined`() {
    assertNull(CompletableFuture.supplyAsync { currentSnapshotRecording() }.join())
    assertFailsWith<IllegalStateException> {
      withSnapshotRecording(SnapshotRecording.ALL) {
        assertEquals(SnapshotRecording.ALL, currentSnapshotRecording())
        throw IllegalStateException("test")
      }
    }
    assertEquals(SnapshotRecording.MISSING, currentSnapshotRecording())
  }

  @Nested inner class Inherited {
    @Test fun `nested class inherits the outer setting`() { assertEquals(SnapshotRecording.MISSING, currentSnapshotRecording()) }
  }

  @Nested @RecordSnapshots(SnapshotRecording.ALL)
  inner class Inner {
    @Test fun `nested class setting overrides outer`() { assertEquals(SnapshotRecording.ALL, currentSnapshotRecording()) }
    @Test @RecordSnapshots(SnapshotRecording.NONE)
    fun `nested method setting overrides nested class`() { assertEquals(SnapshotRecording.NONE, currentSnapshotRecording()) }
  }
}
