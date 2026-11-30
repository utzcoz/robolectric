package org.robolectric.runner.common;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import org.robolectric.annotation.Config;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;
import org.robolectric.util.inject.Injector;

/** Default implementation of {@link RobolectricSession}. */
final class DefaultRobolectricSession implements RobolectricSession {
  private final SandboxSetup setup;
  private final Planner planner;
  private final Sandboxes sandboxes;
  @Nullable private final RobolectricSessionListener listener;
  private final ConcurrentHashMap<EnvironmentConfiguration, SandboxKey> sandboxKeys =
      new ConcurrentHashMap<>();
  private volatile boolean closed;

  /**
   * Serializes application setup and teardown across environments in this session because
   * Robolectric modifies JVM-wide state (such as security providers and the default {@link
   * Locale}).
   */
  final Object applicationStateLock = new Object();

  // Guarded by applicationStateLock: open environments oldest first and JVM locale prior to first.
  private final LinkedHashSet<DefaultRobolectricEnvironment> openEnvironments =
      new LinkedHashSet<>();
  @Nullable private Locale localeWithoutEnvironments;

  // Guarded by applicationStateLock: active sandbox leases.
  private final LinkedHashSet<DefaultRobolectricSandbox> leases = new LinkedHashSet<>();

  DefaultRobolectricSession(
      Properties properties,
      @Nullable Properties manifestProperties,
      List<String> sharedPackages,
      @Nullable RobolectricSessionListener listener,
      boolean shareSandboxes) {
    JvmSetup.ensureInitialized();
    Injector injector = new Injector.Builder().bind(Properties.class, properties).build();
    this.setup = new SandboxSetup(injector, sharedPackages);
    this.planner = new Planner(injector, properties, manifestProperties);
    this.sandboxes = shareSandboxes ? new SharedSandboxPool() : new SandboxPool(injector);
    this.listener = listener;
  }

  SandboxSetup setup() {
    return setup;
  }

  @Nullable
  RobolectricSessionListener listener() {
    return listener;
  }

  @Override
  public List<Configuration> plan(Class<?> testClass, @Nullable Method testMethod) {
    Objects.requireNonNull(testClass, "testClass");
    checkOpen();
    return planner.plan(testClass, testMethod);
  }

  @Override
  public List<Configuration> plan(Config config, Enum<?>... modes) {
    Objects.requireNonNull(config, "config");
    Objects.requireNonNull(modes, "modes");
    checkOpen();
    return planner.plan(config, Arrays.asList(modes));
  }

  @Override
  public RobolectricEnvironment open(Configuration configuration) {
    Objects.requireNonNull(configuration, "configuration");
    long startNanos = System.nanoTime();
    DefaultRobolectricSandbox lease = lease(configuration);
    try {
      return lease.open((EnvironmentConfiguration) configuration, true, startNanos);
    } catch (Throwable e) {
      lease.close();
      throw DefaultRobolectricSandbox.sneakyThrow(e);
    }
  }

  @Override
  public SandboxKey sandboxKey(Configuration configuration) {
    Objects.requireNonNull(configuration, "configuration");
    checkOpen();
    if (!(configuration instanceof EnvironmentConfiguration)) {
      throw new IllegalArgumentException(
          "The session takes a configuration that plan returned, which "
              + configuration
              + " is not");
    }
    return sandboxKeys.computeIfAbsent((EnvironmentConfiguration) configuration, setup::key);
  }

  @Override
  public DefaultRobolectricSandbox lease(Configuration configuration) {
    SandboxKey key = sandboxKey(configuration);
    Sandboxes.Lease acquired = sandboxes.acquire(key.identity());
    DefaultRobolectricSandbox lease;
    try {
      lease = new DefaultRobolectricSandbox(this, key, acquired.sandbox(), acquired.created());
    } catch (Throwable e) {
      sandboxes.release(acquired.sandbox());
      throw DefaultRobolectricSandbox.sneakyThrow(e);
    }
    boolean closedMeanwhile;
    synchronized (applicationStateLock) {
      leases.add(lease);
      closedMeanwhile = closed;
    }
    if (closedMeanwhile) {
      lease.close();
      throw new IllegalStateException("The session is closed");
    }
    return lease;
  }

  /** Called with {@link #applicationStateLock} held before setting up an environment. */
  void beforeSetUp() {
    if (openEnvironments.isEmpty()) {
      localeWithoutEnvironments = Locale.getDefault();
    }
  }

  /** Called with {@link #applicationStateLock} held once an environment is set up. */
  void afterSetUp(DefaultRobolectricEnvironment environment) {
    openEnvironments.add(environment);
  }

  /**
   * Called with {@link #applicationStateLock} held once an environment is torn down or fails to set
   * up. Restores the locale of the most recently opened remaining environment, or the original JVM
   * locale once all environments close.
   */
  void afterTearDown(DefaultRobolectricEnvironment environment) {
    openEnvironments.remove(environment);
    Locale restored = localeWithoutEnvironments;
    for (DefaultRobolectricEnvironment remaining : openEnvironments) {
      if (remaining.locale() != null) {
        restored = remaining.locale();
      }
    }
    if (restored != null) {
      Locale.setDefault(restored);
    }
  }

  void release(DefaultRobolectricSandbox lease) {
    boolean removed;
    synchronized (applicationStateLock) {
      removed = leases.remove(lease);
    }
    if (removed) {
      sandboxes.release(lease.sandbox());
    }
  }

  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    try {
      List<DefaultRobolectricSandbox> activeLeases;
      synchronized (applicationStateLock) {
        activeLeases = new ArrayList<>(leases);
      }
      for (DefaultRobolectricSandbox lease : activeLeases) {
        lease.close();
      }
    } finally {
      sandboxes.shutdown();
    }
  }

  private void checkOpen() {
    if (closed) {
      throw new IllegalStateException("The session is closed");
    }
  }
}
