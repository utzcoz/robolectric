package org.robolectric.runner.common;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import org.robolectric.internal.AndroidSandbox;
import org.robolectric.internal.DefaultInjector;
import org.robolectric.internal.SandboxManager;
import org.robolectric.plugins.SdkCollection;
import org.robolectric.util.inject.Injector;

/** Acquires and releases {@link AndroidSandbox} instances for a {@link RobolectricSession}. */
interface Sandboxes {
  final class Lease {
    private final AndroidSandbox sandbox;
    private final boolean created;

    Lease(AndroidSandbox sandbox, boolean created) {
      this.sandbox = sandbox;
      this.created = created;
    }

    AndroidSandbox sandbox() {
      return sandbox;
    }

    boolean created() {
      return created;
    }
  }

  Lease acquire(SandboxIdentity identity);

  void release(AndroidSandbox sandbox);

  void shutdown();
}

/**
 * Private per-session sandbox pool. Reuses idle sandboxes and allocates a new one when all matching
 * sandboxes are currently leased so concurrent environments do not block each other.
 */
final class SandboxPool implements Sandboxes {
  static final int SANDBOXES_PER_SDK = 3;

  private final SandboxManager.SandboxBuilder builder;
  private final SdkCollection sdks;
  private final int maxSize;

  // Guarded by this: all sandboxes owned by the pool and idle sandboxes (LRU first).
  private final IdentityHashMap<AndroidSandbox, SandboxIdentity> keys = new IdentityHashMap<>();
  private final ArrayDeque<AndroidSandbox> idle = new ArrayDeque<>();

  SandboxPool(Injector injector) {
    this.builder = injector.getInstance(SandboxManager.SandboxBuilder.class);
    this.sdks = injector.getInstance(SdkCollection.class);
    this.maxSize = sdks.getSupportedSdks().size() * SANDBOXES_PER_SDK;
  }

  @Override
  public Lease acquire(SandboxIdentity identity) {
    AndroidSandbox reused = null;
    synchronized (this) {
      Iterator<AndroidSandbox> descending = idle.descendingIterator();
      while (descending.hasNext()) {
        AndroidSandbox candidate = descending.next();
        if (identity.equals(keys.get(candidate)) && !candidate.isShutdown()) {
          descending.remove();
          reused = candidate;
          break;
        }
      }
    }
    if (reused != null) {
      return new Lease(reused, false);
    }
    AndroidSandbox sandbox = identity.build(builder, sdks);
    synchronized (this) {
      keys.put(sandbox, identity);
    }
    return new Lease(sandbox, true);
  }

  @Override
  public void release(AndroidSandbox sandbox) {
    List<AndroidSandbox> evicted = new ArrayList<>();
    synchronized (this) {
      if (!keys.containsKey(sandbox)) {
        return;
      }
      idle.addLast(sandbox);
      while (keys.size() > maxSize && !idle.isEmpty()) {
        AndroidSandbox eldest = idle.removeFirst();
        keys.remove(eldest);
        evicted.add(eldest);
      }
    }
    for (AndroidSandbox candidate : evicted) {
      if (!candidate.isShutdown()) {
        candidate.shutdown();
      }
    }
  }

  @Override
  public void shutdown() {
    List<AndroidSandbox> toShutdown;
    synchronized (this) {
      toShutdown = new ArrayList<>(keys.keySet());
      keys.clear();
      idle.clear();
    }
    for (AndroidSandbox sandbox : toShutdown) {
      if (!sandbox.isShutdown()) {
        sandbox.shutdown();
      }
    }
  }
}

/**
 * Shares sandboxes through Robolectric's JVM-wide {@link SandboxManager} from {@link
 * DefaultInjector}, so sessions, {@code RobolectricTestRunner}, and the JUnit Platform engine reuse
 * the same sandboxes when their identities match.
 */
final class SharedSandboxPool implements Sandboxes {
  private static final Set<AndroidSandbox> seenSandboxes =
      Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

  private final SandboxManager sandboxManager;

  SharedSandboxPool() {
    this.sandboxManager = DefaultInjector.get().getInstance(SandboxManager.class);
  }

  @Override
  public Lease acquire(SandboxIdentity identity) {
    AndroidSandbox sandbox =
        sandboxManager.getAndroidSandbox(
            identity.instrumentation(),
            identity.sdk(),
            identity.resourcesMode(),
            identity.looperMode(),
            identity.graphicsMode());
    boolean created = seenSandboxes.add(sandbox);
    return new Lease(sandbox, created);
  }

  @Override
  public void release(AndroidSandbox sandbox) {
    // Lifecycle of shared sandboxes is owned by DefaultInjector's SandboxManager.
  }

  @Override
  public void shutdown() {
    // Do not shut down JVM-wide shared sandboxes when one session closes.
  }
}
