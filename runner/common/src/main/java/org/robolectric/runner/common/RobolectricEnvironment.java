package org.robolectric.runner.common;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

/**
 * An Android environment: an application set up in a Robolectric sandbox for one Android SDK. It is
 * ready to use when returned and torn down when closed.
 *
 * <p>Android classes exist only inside the sandbox, so code that uses them has to be loaded by
 * {@link #classLoader()} and run with {@link #run(Callable)} or {@link #mainThreadExecutor()}.
 *
 * <p>This API is experimental and may change in future releases.
 */
public interface RobolectricEnvironment extends AutoCloseable {
  /**
   * Returns the configuration that this environment was opened for. Its {@code Config} has the SDK
   * of this environment as its only entry.
   */
  Configuration configuration();

  /** Returns the class loader of the sandbox, which loads the Android SDK and instrumented code. */
  ClassLoader classLoader();

  /**
   * Runs the action on the main thread of the sandbox (Android's main thread) with {@link
   * #classLoader()} as the thread's context class loader, and returns its result. Any exception the
   * action throws is rethrown as is. Calling this from inside an action runs the nested action in
   * place.
   *
   * @throws IllegalStateException if the environment is closed
   */
  <T> T run(Callable<T> action) throws Exception;

  /**
   * Returns a non-blocking {@link Executor} that schedules commands on Android's main thread with
   * {@link #classLoader()} as the thread's context class loader.
   *
   * <p>Suitable for coroutine dispatchers and asynchronous frameworks that cannot hold the main
   * thread in a blocking wrapper. Throws {@link RejectedExecutionException} once the environment is
   * closed.
   */
  Executor mainThreadExecutor();

  /**
   * Returns the class with the same name as {@code original} loaded by {@link #classLoader()}.
   * Classes that the sandbox does not acquire (such as JDK or shared framework classes) are
   * returned as they are.
   */
  Class<?> loadClass(Class<?> original);

  /**
   * Tears down the current application, resets Robolectric and Android state, and sets up a fresh
   * application in place using the same sandbox and {@link #configuration()}.
   *
   * <p>Intended for persistent environments such as REPLs or preview renderers that want to clear
   * application state without re-leasing the sandbox.
   *
   * @throws IllegalStateException if the environment is closed
   */
  void reset();

  /**
   * Adds what the environment knows about why a test running in it may have failed (such as
   * unexecuted tasks left on the main looper) to {@code failure} as suppressed exceptions.
   */
  void diagnoseFailure(Throwable failure);

  /** Tears down the environment. Closing an already closed environment does nothing. */
  @Override
  void close();
}
