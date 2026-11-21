package dev.knapshots.testing.junit

import dev.knapshots.testing.snapshot.SnapshotRecording
import dev.knapshots.testing.snapshot.withSnapshotRecording
import java.lang.reflect.Method
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.extension.ExtensionContext
import org.junit.jupiter.api.extension.InvocationInterceptor
import org.junit.jupiter.api.extension.ReflectiveInvocationContext

/** Overrides snapshot recording for a JUnit test or test class, including nested test classes. */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@java.lang.annotation.Inherited
@ExtendWith(SnapshotRecordingExtension::class)
public annotation class RecordSnapshots(val value: SnapshotRecording)

/** Applies the closest recording annotation during a test and its per-test setup and teardown. */
public class SnapshotRecordingExtension : InvocationInterceptor {
  private fun mode(context: ExtensionContext): SnapshotRecording {
    context.testMethod.orElse(null)?.getAnnotation(RecordSnapshots::class.java)?.let { return it.value }
    var type: Class<*>? = context.testClass.orElse(null)
    while (type != null) {
      type.getAnnotation(RecordSnapshots::class.java)?.let { return it.value }
      type = type.enclosingClass
    }
    error("SnapshotRecordingExtension requires @RecordSnapshots on the test or its class.")
  }

  override fun interceptTestMethod(
    invocation: InvocationInterceptor.Invocation<Void>,
    invocationContext: ReflectiveInvocationContext<Method>,
    extensionContext: ExtensionContext,
  ) {
    withSnapshotRecording(mode(extensionContext)) { invocation.proceed() }
  }

  override fun interceptTestTemplateMethod(
    invocation: InvocationInterceptor.Invocation<Void>,
    invocationContext: ReflectiveInvocationContext<Method>,
    extensionContext: ExtensionContext,
  ) {
    withSnapshotRecording(mode(extensionContext)) { invocation.proceed() }
  }
  override fun interceptBeforeEachMethod(
    invocation: InvocationInterceptor.Invocation<Void>,
    invocationContext: ReflectiveInvocationContext<Method>,
    extensionContext: ExtensionContext,
  ) {
    withSnapshotRecording(mode(extensionContext)) { invocation.proceed() }
  }

  override fun interceptAfterEachMethod(
    invocation: InvocationInterceptor.Invocation<Void>,
    invocationContext: ReflectiveInvocationContext<Method>,
    extensionContext: ExtensionContext,
  ) {
    withSnapshotRecording(mode(extensionContext)) { invocation.proceed() }
  }

}
