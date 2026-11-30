package dev.knapshots.testing.compiler

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class InlineCompilerIntegrationTest {
  @Test fun `records a missing snapshot then asks for review`(@TempDir directory: Path) {
    val file = directory.resolve("Sample.kt")
    Files.writeString(file, "fun test() {\n  fir()\n}\n")
    val failure = assertFailsWith<AssertionError> {
      assertCompiler("class A", "2.4.21", CompilerHost {
        CompilerResult(true, captures = mapOf(CompilerSnapshotKind.FIR to "class A"))
      }, record = SnapshotRecording.MISSING) { fir(location = InlineSnapshotLocation(file, 2)) }
    }
    assertContains(failure.message.orEmpty(), "review and rerun")
    assertContains(Files.readString(file), "class A")
    assertContains(Files.readString(file), "fir(\"\"\"")
  }

  @Test fun `never records failed compilations`(@TempDir directory: Path) {
    val file = directory.resolve("Sample.kt")
    val original = "fun test() {\n  fir()\n}\n"
    Files.writeString(file, original)
    assertFailsWith<AssertionError> {
      assertCompiler("class A", "2.4.21", CompilerHost { CompilerResult(false) }, record = SnapshotRecording.MISSING) { fir(location = InlineSnapshotLocation(file, 2)) }
    }
    kotlin.test.assertEquals(original, Files.readString(file))
  }
  @org.junit.jupiter.api.Test fun `records and compares bytecode snapshots`(@org.junit.jupiter.api.io.TempDir directory: java.nio.file.Path) {
    val file = directory.resolve("BytecodeTest.kt")
    java.nio.file.Files.writeString(file, "fun test() {\n  bytecode()\n}\n")
    val host = CompilerHost { request ->
      kotlin.test.assertEquals(setOf(CompilerSnapshotKind.BYTECODE), request.captures)
      CompilerResult(true, captures = mapOf(CompilerSnapshotKind.BYTECODE to "CLASS fixture/A"))
    }
    kotlin.test.assertFailsWith<AssertionError> {
      assertCompiler("class A", "2.4.21", host, record = SnapshotRecording.ALL) { bytecode(location = InlineSnapshotLocation(file, 2)) }
    }
    kotlin.test.assertContains(java.nio.file.Files.readString(file), "CLASS fixture/A")
    assertCompiler("class A", "2.4.21", host) { bytecode(SnapshotExpectation("CLASS fixture/A")) }
  }
  @org.junit.jupiter.api.Test fun `discovers recording calls in an explicit source root`(@org.junit.jupiter.api.io.TempDir directory: java.nio.file.Path) {
    val source = directory.resolve("dev/knapshots/testing/compiler/InlineCompilerIntegrationTest.kt")
    java.nio.file.Files.createDirectories(source.parent)
    java.nio.file.Files.writeString(source, "// source fixture")
    val location = discoverInlineSnapshotLocation(listOf(directory))
    kotlin.test.assertEquals(source, location.file)
    kotlin.test.assertTrue(location.line > 0)
  }
  @Test fun `discovers test sources in a project module`(@TempDir directory: Path) {
    val source = directory.resolve("fixture/src/test/kotlin/dev/knapshots/testing/compiler/InlineCompilerIntegrationTest.kt")
    Files.createDirectories(source.parent)
    Files.writeString(source, "// test fixture")
    val previous = System.getProperty("user.dir")
    try {
      System.setProperty("user.dir", directory.toString())
      kotlin.test.assertEquals(source, discoverInlineSnapshotLocation().file)
      val duplicate = directory.resolve("other/src/test/kotlin/dev/knapshots/testing/compiler/InlineCompilerIntegrationTest.kt")
      Files.createDirectories(duplicate.parent)
      Files.writeString(duplicate, "// duplicate")
      assertFailsWith<IllegalStateException> { discoverInlineSnapshotLocation() }
    } finally {
      System.setProperty("user.dir", previous)
    }
  }

}
