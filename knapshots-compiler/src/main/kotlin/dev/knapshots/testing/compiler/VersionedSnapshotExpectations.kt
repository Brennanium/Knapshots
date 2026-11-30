package dev.knapshots.testing.compiler

/** A default snapshot and optional compiler-version-specific snapshots. */
public class VersionedSnapshotExpectations {
  /** @suppress */
  public class Entry internal constructor(val expected: String?, private val location: InlineSnapshotLocation?, private val frames: Array<StackTraceElement>, val call: String) {
    /** @suppress */
    public fun recordingLocation(): InlineSnapshotLocation = location ?: discoverInlineSnapshotLocation(frames)
  }
  private val variants = dev.knapshots.testing.snapshot.internal.SnapshotVariants<Entry>(
    "A versioned snapshot requires default(...).", "version selector",
  )

  public fun default(expected: String? = null, location: InlineSnapshotLocation? = null) {
    variants.default(Entry(expected, location, Throwable().stackTrace, "default"))
  }

  public fun versioned(selector: String, expected: String? = null, location: InlineSnapshotLocation? = null) {
    variants.versioned(selector, Entry(expected, location, Throwable().stackTrace, "versioned"))
  }

  /** @suppress */
  public fun selected(version: String): Entry = variants.selected { selectCompilerVersion(it, version) }

}
