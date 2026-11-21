package dev.knapshots.testing.snapshot

/** Selects when an inline snapshot is written. */
public enum class SnapshotRecording { NONE, MISSING, FAILED, ALL }

private val scopedRecording = ThreadLocal<SnapshotRecording?>()

/** The recording mode for the current test thread, if one has been explicitly scoped. */
public fun currentSnapshotRecording(): SnapshotRecording? = scopedRecording.get()

/** Apply a recording mode for this operation, restoring the previous mode even if it fails.
 *
 * The scope is confined to the current thread; it is not propagated to child threads or coroutines.
 */
public fun <T> withSnapshotRecording(recording: SnapshotRecording, operation: () -> T): T {
  val previous = scopedRecording.get()
  scopedRecording.set(recording)
  return try { operation() } finally {
    if (previous == null) scopedRecording.remove() else scopedRecording.set(previous)
  }
}

/** Applies the same recording policy regardless of the source of a snapshot. */
public fun shouldRecordSnapshot(
  recording: SnapshotRecording,
  missing: Boolean,
  differs: Boolean,
  versionMissing: Boolean = false,
): Boolean = when (recording) {
  SnapshotRecording.NONE -> false
  SnapshotRecording.MISSING -> missing || versionMissing
  SnapshotRecording.FAILED -> differs
  SnapshotRecording.ALL -> true
}

/** Whether a recording mode could write this expectation; useful for capturing its source safely. */
public fun mayRecordSnapshot(recording: SnapshotRecording, missing: Boolean, versionMissing: Boolean = false): Boolean =
  when (recording) {
    SnapshotRecording.NONE -> false
    SnapshotRecording.MISSING -> missing || versionMissing
    SnapshotRecording.FAILED, SnapshotRecording.ALL -> true
  }
