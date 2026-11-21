package dev.knapshots.testing.compiler

import dev.knapshots.testing.snapshot.SnapshotRecording
import dev.knapshots.testing.snapshot.withSnapshotRecording
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class ScopedRecordingTest {
  @Test fun `scoped recording overrides the project default`() {
    withSnapshotRecording(SnapshotRecording.FAILED) {
      assertEquals(SnapshotRecording.FAILED, configuredRecording())
      withSnapshotRecording(SnapshotRecording.NONE) {
        assertEquals(SnapshotRecording.NONE, configuredRecording())
      }
      assertEquals(SnapshotRecording.FAILED, configuredRecording())
    }
  }
}
