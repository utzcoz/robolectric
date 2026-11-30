package org.robolectric.runner.common;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

/**
 * A sandbox leased from {@link RobolectricSession#lease}: Robolectric's class loader and main
 * thread for one Android SDK, without an application set up in it. Configurations with the same
 * {@link #key()} can be {@link #prepare(Configuration) prepared} in it for class-level setup and
 * {@link #open(Configuration) opened} in it, one at a time.
 *
 * <p>This API is experimental and may change in future releases.
 */
public interface RobolectricSandbox extends AutoCloseable {
  /** Returns the key of the configurations that this sandbox can prepare and open. */
  SandboxKey key();

  /** Returns the class loader of the sandbox, which loads the Android SDK and instrumented code. */
  ClassLoader classLoader();

  /**
   * Runs the action on the main thread of the sandbox (Android's main thread) with {@link
   * #classLoader()} as the thread's context class loader, and returns its result. Any exception the
   * action throws is rethrown as is. Calling this from inside an action, or from inside {@link
   * RobolectricEnvironment#run(Callable)} of an environment in this sandbox, runs the nested action
   * in place.
   *
   * @throws IllegalStateException if the sandbox is closed
   */
  <T> T run(Callable<T> action) throws Exception;

  /**
   * Returns a non-blocking {@link Executor} that schedules commands on Android's main thread with
   * {@link #classLoader()} as the thread's context class loader.
   *
   * <p>Throws {@link RejectedExecutionException} once the sandbox is closed.
   */
  Executor mainThreadExecutor();

  /**
   * Returns the class with the same name as {@code original} loaded by {@link #classLoader()}, as
   * {@link RobolectricEnvironment#loadClass(Class)} does.
   */
  Class<?> loadClass(Class<?> original);

  /**
   * Configures the sandbox for {@code configuration} without setting up an application: its
   * shadows, its modes, and the configuration exposed by {@code ConfigurationRegistry}.
   *
   * @throws IllegalArgumentException if {@code configuration} was not planned by the owning session
   *     or its sandbox key does not match {@link #key()}
   * @throws IllegalStateException if the sandbox is closed or an environment is currently open in
   *     it
   */
  void prepare(Configuration configuration);

  /**
   * Sets up the Android environment for {@code configuration} in this sandbox and returns it.
   * Closing the returned environment tears it down and leaves this sandbox leased so another
   * environment can be opened.
   *
   * @throws IllegalArgumentException if {@code configuration} was not planned by the owning session
   *     or its sandbox key does not match {@link #key()}
   * @throws IllegalStateException if the sandbox is closed or an environment is currently open in
   *     it
   */
  RobolectricEnvironment open(Configuration configuration);

  /**
   * Returns the sandbox to the session after closing any environment still open in it. Closing an
   * already closed sandbox does nothing.
   */
  @Override
  void close();
}
