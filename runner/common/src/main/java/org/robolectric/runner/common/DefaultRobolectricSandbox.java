package org.robolectric.runner.common;

import java.time.Duration;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.robolectric.internal.AndroidSandbox;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

/** A leased sandbox in which at most one {@link RobolectricEnvironment} is open at a time. */
final class DefaultRobolectricSandbox implements RobolectricSandbox {
  // Sandboxes across the JVM that currently have an open environment or are being configured.
  private static final Set<AndroidSandbox> busy =
      Collections.newSetFromMap(new IdentityHashMap<>());

  private final DefaultRobolectricSession session;
  private final SandboxKey key;
  private final AndroidSandbox sandbox;
  private final Thread mainThread;
  private final AtomicBoolean closed = new AtomicBoolean();
  private final AtomicReference<DefaultRobolectricEnvironment> environment =
      new AtomicReference<>();
  private final AtomicBoolean newlyCreated;
  private final Executor mainThreadExecutor;

  DefaultRobolectricSandbox(
      DefaultRobolectricSession session, SandboxKey key, AndroidSandbox sandbox, boolean created) {
    this.session = session;
    this.key = key;
    this.sandbox = sandbox;
    this.mainThread = sandbox.runOnMainThread(Thread::currentThread);
    this.newlyCreated = new AtomicBoolean(created);
    this.mainThreadExecutor =
        command -> {
          Objects.requireNonNull(command, "command");
          if (closed.get()) {
            throw new RejectedExecutionException("The sandbox for " + key + " is closed");
          }
          sandbox.executeOnMainThread(() -> {
            if (!closed.get()) {
              withSandboxClassLoader(() -> {
                command.run();
                return null;
              });
            }
          });
        };
  }

  AndroidSandbox sandbox() {
    return sandbox;
  }

  @Override
  public SandboxKey key() {
    return key;
  }

  @Override
  public ClassLoader classLoader() {
    return sandbox.getRobolectricClassLoader();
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
    Objects.requireNonNull(original, "original");
    if (original.isPrimitive()) {
      return original;
    }
    try {
      return Class.forName(original.getName(), false, classLoader());
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("Cannot load " + original.getName() + " in sandbox", e);
    }
  }

  @Override
  public void prepare(Configuration configuration) {
    Objects.requireNonNull(configuration, "configuration");
    checkOpen();
    EnvironmentConfiguration fitting = fitting(configuration);
    claim(sandbox);
    try {
      session.setup().configure(sandbox, fitting);
    } finally {
      free(sandbox);
    }
  }

  @Override
  public RobolectricEnvironment open(Configuration configuration) {
    Objects.requireNonNull(configuration, "configuration");
    return open(fitting(configuration), false, System.nanoTime());
  }

  RobolectricEnvironment open(
      EnvironmentConfiguration configuration, boolean ownsLease, long startNanos) {
    checkOpen();
    claim(sandbox);
    DefaultRobolectricEnvironment opened;
    try {
      session.setup().configure(sandbox, configuration);
      opened = new DefaultRobolectricEnvironment(session, configuration, this, ownsLease);
      environment.set(opened);
      opened.setUp();
    } catch (Throwable e) {
      environment.set(null);
      free(sandbox);
      throw sneakyThrow(e);
    }
    Duration duration = Duration.ofNanos(System.nanoTime() - startNanos);
    RobolectricSessionListener listener = session.listener();
    if (listener != null) {
      listener.environmentOpened(configuration, newlyCreated.getAndSet(false), duration);
    }
    return opened;
  }

  void environmentClosed(DefaultRobolectricEnvironment closedEnvironment, Duration duration) {
    environment.compareAndSet(closedEnvironment, null);
    free(sandbox);
    if (closedEnvironment.ownsLease()) {
      close();
    }
    RobolectricSessionListener listener = session.listener();
    if (listener != null) {
      listener.environmentClosed(closedEnvironment.configuration(), duration);
    }
  }

  @Override
  public void close() {
    if (closed.compareAndSet(false, true)) {
      try {
        DefaultRobolectricEnvironment active = environment.get();
        if (active != null) {
          active.close();
        }
      } finally {
        session.release(this);
      }
    }
  }

  <T> T onMainThread(Callable<T> action) {
    if (Thread.currentThread() == mainThread) {
      return withSandboxClassLoader(action);
    }
    return sandbox.runOnMainThread(() -> withSandboxClassLoader(action));
  }

  void executeOnMainThread(Runnable command, AtomicBoolean environmentClosed) {
    sandbox.executeOnMainThread(() -> {
      if (!closed.get() && !environmentClosed.get()) {
        withSandboxClassLoader(() -> {
          command.run();
          return null;
        });
      }
    });
  }

  private <T> T withSandboxClassLoader(Callable<T> action) {
    Thread thread = Thread.currentThread();
    ClassLoader prior = thread.getContextClassLoader();
    thread.setContextClassLoader(classLoader());
    try {
      return action.call();
    } catch (Throwable e) {
      throw sneakyThrow(e);
    } finally {
      thread.setContextClassLoader(prior);
    }
  }

  private void checkOpen() {
    if (closed.get()) {
      throw new IllegalStateException("The sandbox for " + key + " is closed");
    }
  }

  private EnvironmentConfiguration fitting(Configuration configuration) {
    SandboxKey fits = session.sandboxKey(configuration);
    if (!fits.equals(key)) {
      throw new IllegalArgumentException(
          configuration + " needs a sandbox for " + fits + ", not for " + key);
    }
    return (EnvironmentConfiguration) configuration;
  }

  private static void claim(AndroidSandbox sandbox) {
    boolean claimed;
    synchronized (busy) {
      claimed = busy.add(sandbox);
    }
    if (!claimed) {
      throw new IllegalStateException(
          "An environment is open in the sandbox, or it is being configured");
    }
  }

  private static void free(AndroidSandbox sandbox) {
    synchronized (busy) {
      busy.remove(sandbox);
    }
  }

  @SuppressWarnings("unchecked")
  static <E extends Throwable> RuntimeException sneakyThrow(Throwable throwable) throws E {
    throw (E) throwable;
  }
}
