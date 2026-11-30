package org.robolectric.runner.common;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.robolectric.internal.AndroidSandbox;

/** Default implementation of {@link RobolectricEnvironment}. */
final class DefaultRobolectricEnvironment implements RobolectricEnvironment {
  private final DefaultRobolectricSession session;
  private final EnvironmentConfiguration configuration;
  private final DefaultRobolectricSandbox lease;
  private final boolean ownsLease;
  private final AndroidSandbox sandbox;
  private final AtomicBoolean closed = new AtomicBoolean();
  private final Executor mainThreadExecutor;
  @Nullable private volatile Locale locale;

  DefaultRobolectricEnvironment(
      DefaultRobolectricSession session,
      EnvironmentConfiguration configuration,
      DefaultRobolectricSandbox lease,
      boolean ownsLease) {
    this.session = session;
    this.configuration = configuration;
    this.lease = lease;
    this.ownsLease = ownsLease;
    this.sandbox = lease.sandbox();
    this.mainThreadExecutor =
        command -> {
          Objects.requireNonNull(command, "command");
          if (closed.get()) {
            throw new RejectedExecutionException(
                "The environment for " + configuration + " is closed");
          }
          lease.executeOnMainThread(command, closed);
        };
  }

  boolean ownsLease() {
    return ownsLease;
  }

  @Nullable
  Locale locale() {
    return locale;
  }

  @Override
  public EnvironmentConfiguration configuration() {
    return configuration;
  }

  @Override
  public ClassLoader classLoader() {
    return lease.classLoader();
  }

  void setUp() {
    synchronized (session.applicationStateLock) {
      session.beforeSetUp();
      try {
        onMainThread(() -> {
          sandbox
              .getTestEnvironment()
              .setUpApplicationState(configuration.name(), configuration, configuration.manifest());
          return null;
        });
        locale = Locale.getDefault();
        session.afterSetUp(this);
      } catch (Throwable e) {
        try {
          onMainThread(() -> {
            sandbox.getTestEnvironment().resetState();
            return null;
          });
        } catch (Throwable resetFailure) {
          e.addSuppressed(resetFailure);
        }
        session.afterTearDown(this);
        throw DefaultRobolectricSandbox.sneakyThrow(e);
      }
    }
  }

  @Override
  public <T> T run(Callable<T> action) throws Exception {
    Objects.requireNonNull(action, "action");
    checkOpen();
    return onMainThread(action);
  }

  @Override
  public Executor mainThreadExecutor() {
    return mainThreadExecutor;
  }

  @Override
  public Class<?> loadClass(Class<?> original) {
    return lease.loadClass(original);
  }

  @Override
  public void reset() {
    checkOpen();
    long startNanos = System.nanoTime();
    boolean failed = false;
    try {
      synchronized (session.applicationStateLock) {
        checkOpen();
        try {
          onMainThread(() -> {
            try {
              sandbox.getTestEnvironment().tearDownApplication();
            } finally {
              Thread.interrupted();
              sandbox.getTestEnvironment().resetState();
            }
            return null;
          });
          onMainThread(() -> {
            sandbox
                .getTestEnvironment()
                .setUpApplicationState(
                    configuration.name(), configuration, configuration.manifest());
            return null;
          });
          locale = Locale.getDefault();
        } catch (Throwable e) {
          failed = true;
          closed.set(true);
          try {
            onMainThread(() -> {
              Thread.interrupted();
              sandbox.getTestEnvironment().resetState();
              return null;
            });
          } catch (Throwable resetFailure) {
            e.addSuppressed(resetFailure);
          }
          session.afterTearDown(this);
          throw DefaultRobolectricSandbox.sneakyThrow(e);
        }
      }
    } finally {
      if (failed) {
        lease.environmentClosed(this, Duration.ofNanos(System.nanoTime() - startNanos));
      }
    }
  }

  @Override
  public void diagnoseFailure(Throwable failure) {
    Objects.requireNonNull(failure, "failure");
    if (!closed.get()) {
      onMainThread(() -> {
        try {
          sandbox.getTestEnvironment().checkStateAfterTestFailure(failure);
        } catch (Throwable t) {
          throw DefaultRobolectricSandbox.sneakyThrow(t);
        }
        return null;
      });
    }
  }

  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) {
      return;
    }
    long startNanos = System.nanoTime();
    try {
      synchronized (session.applicationStateLock) {
        try {
          onMainThread(() -> {
            try {
              sandbox.getTestEnvironment().tearDownApplication();
            } finally {
              // An interrupt left over from user code would break later environments.
              Thread.interrupted();
              sandbox.getTestEnvironment().resetState();
            }
            return null;
          });
        } finally {
          session.afterTearDown(this);
        }
      }
    } finally {
      lease.environmentClosed(this, Duration.ofNanos(System.nanoTime() - startNanos));
    }
  }

  private void checkOpen() {
    if (closed.get()) {
      throw new IllegalStateException("The environment for " + configuration + " is closed");
    }
  }

  private <T> T onMainThread(Callable<T> action) {
    return lease.onMainThread(action);
  }
}
