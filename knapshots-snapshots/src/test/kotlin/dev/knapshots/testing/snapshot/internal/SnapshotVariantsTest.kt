package dev.knapshots.testing.snapshot.internal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SnapshotVariantsTest {
  @Test fun `selects a default or a resolved variant`() {
    val variants = SnapshotVariants<String>("missing default", "selector")
    variants.default("shared")
    variants.versioned("broad", "broad output")
    variants.versioned("specific", "specific output")
    assertEquals("shared", variants.selected { null })
    assertEquals("specific output", variants.selected { selectors ->
      assertEquals(setOf("broad", "specific"), selectors)
      "specific"
    })
  }

  @Test fun `rejects missing and duplicate entries`() {
    val variants = SnapshotVariants<String>("missing default", "selector")
    assertFailsWith<IllegalArgumentException> { variants.selected { null } }
    variants.default("shared")
    assertFailsWith<IllegalStateException> { variants.default("other") }
    variants.versioned("2.5.*", "versioned")
    assertFailsWith<IllegalStateException> { variants.versioned("2.5.*", "duplicate") }
  }
}
