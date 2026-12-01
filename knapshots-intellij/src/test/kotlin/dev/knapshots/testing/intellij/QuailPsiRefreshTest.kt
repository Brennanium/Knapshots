package dev.knapshots.testing.intellij

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class QuailPsiRefreshTest {
  @Test fun `refreshes once only for unresolved positive references on Android Studio 261`() {
    assertTrue(shouldRefreshQuailPsi("AI", 261, waitingForReference = true, refreshed = false))
    assertFalse(shouldRefreshQuailPsi("AI", 261, waitingForReference = true, refreshed = true))
    assertFalse(shouldRefreshQuailPsi("AI", 261, waitingForReference = false, refreshed = false))
    assertFalse(shouldRefreshQuailPsi("AI", 262, waitingForReference = true, refreshed = false))
    assertFalse(shouldRefreshQuailPsi("IU", 261, waitingForReference = true, refreshed = false))
    assertFalse(shouldRefreshQuailPsi(null, 261, waitingForReference = true, refreshed = false))
  }
}
