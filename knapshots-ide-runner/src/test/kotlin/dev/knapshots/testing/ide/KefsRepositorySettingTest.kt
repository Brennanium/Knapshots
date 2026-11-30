package dev.knapshots.testing.ide

import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertContains
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class KefsRepositorySettingTest {
  @Test fun `local and remote repositories use KEFS types`(@TempDir directory: Path) {
    assertEquals("${directory.toRealPath()};PATH", kefsRepositorySetting(directory.toString(), null))
    assertEquals("https://example.com/maven;URL", kefsRepositorySetting(null, "https://example.com/maven/"))
  }

  @Test fun `ambiguous missing and invalid repositories fail`(@TempDir directory: Path) {
    assertFailsWith<IllegalArgumentException> { kefsRepositorySetting(directory.toString(), "https://example.com") }
    assertFailsWith<IllegalArgumentException> { kefsRepositorySetting(null, null) }
    assertFailsWith<IllegalArgumentException> { kefsRepositorySetting(null, "file:///tmp/repo") }
    assertFailsWith<IllegalArgumentException> { kefsRepositorySetting(null, "https://example.com/maven;PATH") }
  }
  @Test fun `bundled plugins need no explicit KEFS repository`() {
    assertNull(kefsProjectSettings(null, null, "example:plugin", true))
    assertFailsWith<IllegalArgumentException> { kefsProjectSettings(null, null, "example:plugin", false) }
  }

  @Test fun `repository based plugins receive a matching descriptor`(@TempDir directory: Path) {
    val settings = requireNotNull(kefsProjectSettings(directory.toString(), null, "example:plugin", true))
    assertContains(settings, "${directory.toRealPath()};PATH")
    assertContains(settings, "EXACT;true;false;example:plugin")
    assertFailsWith<IllegalArgumentException> { kefsProjectSettings(directory.toString(), null, null, true) }
  }

}
