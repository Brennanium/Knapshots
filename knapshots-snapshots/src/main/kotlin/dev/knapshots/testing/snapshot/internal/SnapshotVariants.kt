package dev.knapshots.testing.snapshot.internal

/**
 * Stores a default snapshot and named overrides for assertion DSL implementations.
 *
 * @suppress
 */
public class SnapshotVariants<Value : Any>(
  private val missingDefaultMessage: String,
  private val duplicateSelectorLabel: String,
) {
  private var fallback: Value? = null
  private val overrides = linkedMapOf<String, Value>()

  public fun default(value: Value) {
    check(fallback == null) { "A default snapshot was already specified." }
    fallback = value
  }

  public fun versioned(selector: String, value: Value) {
    check(selector !in overrides) { "Duplicate $duplicateSelectorLabel: $selector." }
    overrides[selector] = value
  }

  public fun selected(resolve: (Set<String>) -> String?): Value {
    val default = requireNotNull(fallback) { missingDefaultMessage }
    val selector = resolve(overrides.keys)
    return selector?.let(overrides::getValue) ?: default
  }
}
