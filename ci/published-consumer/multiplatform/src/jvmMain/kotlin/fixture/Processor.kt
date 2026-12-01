package fixture

import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.KSAnnotated

class Provider : SymbolProcessorProvider {
  override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor = object : SymbolProcessor {
    private var emitted = false
    override fun process(resolver: Resolver): List<KSAnnotated> {
      if (!emitted) {
        emitted = true
        environment.codeGenerator.createNewFile(Dependencies(false), "fixture", "Generated")
          .bufferedWriter().use { it.write("package fixture\nobject Generated\n") }
      }
      return emptyList()
    }
  }
}
