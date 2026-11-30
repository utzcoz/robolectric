package org.robolectric.runner.common;

import java.time.Duration;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

/**
 * Observes what a {@link RobolectricSession} does, for example to report where the time of a test
 * run goes. Callbacks run on the thread that opened or closed the environment.
 *
 * <p>This API is experimental and may change in future releases.
 */
public interface RobolectricSessionListener {
  /**
   * Called when an environment is set up.
   *
   * @param configuration the configuration that the environment was opened for
   * @param sandboxCreated whether a sandbox had to be created for it rather than reused
   * @param duration how long opening the environment took
   */
  default void environmentOpened(
      Configuration configuration, boolean sandboxCreated, Duration duration) {}

  /**
   * Called when an environment is torn down.
   *
   * @param configuration the configuration that the environment was opened for
   * @param duration how long closing the environment took
   */
  default void environmentClosed(Configuration configuration, Duration duration) {}
}
