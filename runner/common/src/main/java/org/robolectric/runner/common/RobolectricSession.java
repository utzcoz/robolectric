package org.robolectric.runner.common;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import javax.annotation.Nullable;
import org.robolectric.annotation.Config;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

/**
 * Entry point for running code in Robolectric's Android environments without tying callers to a
 * specific test runner.
 *
 * <p>Test framework integrations create a session for a run, {@link #plan(Class, Method) plan} the
 * configurations for each test or spec, and {@link #open(Configuration) open} environments (or
 * {@link #lease(Configuration) lease} sandboxes when class-level callbacks must run before
 * application setup).
 *
 * <p>Standalone tools such as REPLs or preview renderers can open an environment directly from a
 * {@link Config} and mode overrides:
 *
 * <pre>{@code
 * try (RobolectricSession session = RobolectricSession.create();
 *     RobolectricEnvironment android =
 *         session.open(new Config.Builder().setSdk(34).build(), GraphicsMode.Mode.NATIVE)) {
 *   android.run(() -> ...);
 * }
 * }</pre>
 *
 * <p>This API is experimental and may change in future releases.
 */
public interface RobolectricSession extends AutoCloseable {
  /**
   * Plans the configurations a test runs with: one per selected supported Android SDK, ordered from
   * lowest API level to highest, taking annotations and {@code robolectric.enabledSdks} into
   * account. Returns an empty list if no SDK is selected.
   *
   * <p>Each returned {@link Configuration} has that single SDK in its {@link Config}. Two planned
   * configurations are equal when their environments are interchangeable.
   *
   * <p>Non-static inner classes inherit configuration from their enclosing class unless overridden.
   *
   * @param testClass the class the test belongs to
   * @param testMethod the test method, or {@code null} for class-level planning
   * @throws IllegalArgumentException if the test's configuration is invalid
   */
  List<Configuration> plan(Class<?> testClass, @Nullable Method testMethod);

  /**
   * Plans configurations for a standalone {@link Config} overlaid onto Robolectric's default
   * configuration, for use outside a test class (such as a REPL or preview renderer). The {@code
   * robolectric.enabledSdks} test filter does not apply.
   *
   * @param config the configuration overlay (if no SDK is specified, selects the default SDK)
   * @param modes optional Robolectric mode enum overrides (such as {@code GraphicsMode.Mode.NATIVE}
   *     or {@code LooperMode.Mode.PAUSED})
   * @throws IllegalStateException if no selected SDK is known and supported on this JVM
   * @throws IllegalArgumentException if a mode enum is not a registered Robolectric mode
   */
  List<Configuration> plan(Config config, Enum<?>... modes);

  /**
   * Sets up and returns an Android environment for a {@code configuration} returned by {@link
   * #plan}.
   *
   * <p>Environments open at the same time in a non-sharing session never share a sandbox, so
   * parallel callers do not interfere with each other.
   *
   * @throws IllegalArgumentException if {@code configuration} was not planned by this session
   */
  RobolectricEnvironment open(Configuration configuration);

  /**
   * Convenience for standalone callers: plans {@code config} and {@code modes} and opens the single
   * resulting environment.
   *
   * @throws IllegalArgumentException if {@link #plan(Config, Enum[])} does not select exactly one
   *     SDK or a mode is invalid
   * @throws IllegalStateException if no selected SDK is known and supported on this JVM
   */
  default RobolectricEnvironment open(Config config, Enum<?>... modes) {
    List<Configuration> configurations = plan(config, modes);
    if (configurations.size() != 1) {
      throw new IllegalArgumentException(
          "Expected exactly one SDK configuration, but planned "
              + configurations.size()
              + ". Specify a single SDK in Config or call plan(...) and open(Configuration).");
    }
    return open(configurations.get(0));
  }

  /**
   * Returns the sandbox key for a {@code configuration} returned by {@link #plan}. Equal keys
   * identify interchangeable sandboxes.
   *
   * @throws IllegalArgumentException if {@code configuration} was not planned by this session
   */
  SandboxKey sandboxKey(Configuration configuration);

  /**
   * Leases a sandbox matching {@code configuration} without setting up an application in it. Close
   * the returned {@link RobolectricSandbox} to release it back to the session.
   *
   * @throws IllegalArgumentException if {@code configuration} was not planned by this session
   */
  RobolectricSandbox lease(Configuration configuration);

  /**
   * Closes any environments and leases still open in this session and shuts down sandboxes owned by
   * this session.
   */
  @Override
  void close();

  /** Creates a session configured from {@link System#getProperties()}. */
  static RobolectricSession create() {
    return builder().build();
  }

  /** Returns a new {@link Builder} for configuring a {@link RobolectricSession}. */
  static Builder builder() {
    return new Builder();
  }

  /** Configures and creates a {@link RobolectricSession}. */
  final class Builder {
    private Properties properties = System.getProperties();
    @Nullable private Properties manifestProperties;
    private final List<String> sharedPackages = new ArrayList<>();
    @Nullable private RobolectricSessionListener listener;
    private boolean shareSandboxes;

    Builder() {}

    /**
     * Sets the Robolectric properties (such as {@code robolectric.enabledSdks}) instead of reading
     * {@link System#getProperties()}.
     */
    public Builder properties(Properties properties) {
      this.properties = Objects.requireNonNull(properties, "properties");
      return this;
    }

    /**
     * Sets explicit build-system manifest properties (using the keys of AGP's {@code
     * com/android/tools/test_config.properties}, such as {@code android_resource_apk}, {@code
     * android_merged_manifest}, {@code android_custom_package}, and {@code
     * android_split_resource_apks}) instead of loading them from the classpath.
     */
    public Builder manifestProperties(Properties manifestProperties) {
      this.manifestProperties = copyProperties(Objects.requireNonNull(manifestProperties));
      return this;
    }

    /**
     * Configures the session to load application resources and manifest metadata from the given
     * resources APK (for example in a REPL or preview renderer without AGP's {@code
     * test_config.properties} on the classpath).
     */
    public Builder resourceApk(Path apkFile) {
      Objects.requireNonNull(apkFile, "apkFile");
      if (this.manifestProperties == null) {
        this.manifestProperties = new Properties();
      }
      this.manifestProperties.setProperty(
          "android_resource_apk", apkFile.toAbsolutePath().toString());
      return this;
    }

    /**
     * Keeps classes whose binary names start with {@code packageName} on the host class loader
     * rather than acquiring them into sandboxes. Test frameworks use this for classes shared across
     * the sandbox boundary (such as assertion or framework runtime types).
     */
    public Builder sharePackage(String packageName) {
      Objects.requireNonNull(packageName, "packageName");
      sharedPackages.add(packageName);
      return this;
    }

    /** Sets the listener notified when environments open and close. */
    public Builder listener(RobolectricSessionListener listener) {
      this.listener = Objects.requireNonNull(listener, "listener");
      return this;
    }

    /**
     * Shares sandboxes through Robolectric's JVM-wide {@link
     * org.robolectric.internal.SandboxManager} (from {@link
     * org.robolectric.internal.DefaultInjector}) so that this session, {@code
     * RobolectricTestRunner}, and Robolectric's JUnit Platform engine reuse the same sandboxes when
     * their {@link SandboxKey} matches.
     *
     * <p>Shared sandboxes cannot have session-specific {@link #sharePackage(String)} rules, and
     * closing the session does not shut them down.
     */
    public Builder shareSandboxes() {
      this.shareSandboxes = true;
      return this;
    }

    /**
     * Builds the session.
     *
     * @throws IllegalStateException if {@link #shareSandboxes()} is combined with {@link
     *     #sharePackage(String)}
     */
    public RobolectricSession build() {
      if (shareSandboxes && !sharedPackages.isEmpty()) {
        throw new IllegalStateException(
            "A session that shares sandboxes cannot have shared packages of its own");
      }
      return new DefaultRobolectricSession(
          properties,
          manifestProperties == null ? null : copyProperties(manifestProperties),
          List.copyOf(sharedPackages),
          listener,
          shareSandboxes);
    }

    private static Properties copyProperties(Properties source) {
      Properties copy = new Properties();
      for (String name : source.stringPropertyNames()) {
        copy.setProperty(name, source.getProperty(name));
      }
      return copy;
    }
  }
}
