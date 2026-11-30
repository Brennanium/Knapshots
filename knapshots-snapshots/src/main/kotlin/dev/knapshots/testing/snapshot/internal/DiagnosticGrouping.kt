package dev.knapshots.testing.snapshot.internal

/**
 * Shared bookkeeping for assertion DSL implementations.
 *
 * @suppress
 */
public class DiagnosticGrouping {
  private var hasGroup = false
  private var addingIndividual = false

  public fun <T> individual(block: () -> T): T {
    check(!addingIndividual) { "Diagnostic expectations cannot be nested." }
    addingIndividual = true
    try { return block() } finally { addingIndividual = false }
  }

  public fun begin(hasDiagnostics: Boolean, hasSnapshot: Boolean, hasIndividuals: Boolean) {
    check(!hasSnapshot && (!hasDiagnostics || (hasIndividuals && (addingIndividual || !hasGroup)))) {
      "Diagnostics can only be specified once."
    }
    if (!addingIndividual) hasGroup = true
  }
}
