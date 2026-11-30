package org.robolectric.runner.common;

import java.util.Objects;

/**
 * Identifies the sandbox that a configuration runs in, as returned by {@link
 * RobolectricSession#sandboxKey}. Two keys are equal if their configurations can share a sandbox.
 *
 * <p>This API is experimental and may change in future releases.
 */
public final class SandboxKey {
  private final SandboxIdentity identity;
  private final String id;

  SandboxKey(SandboxIdentity identity, String id) {
    this.identity = Objects.requireNonNull(identity, "identity");
    this.id = Objects.requireNonNull(id, "id");
  }

  SandboxIdentity identity() {
    return identity;
  }

  /**
   * Returns a short identifier of this key that is the same across JVMs (the SDK API level and a
   * hash of the remaining sandbox settings), suitable for grouping tests or naming forked JVMs.
   */
  public String id() {
    return id;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof SandboxKey)) {
      return false;
    }
    SandboxKey that = (SandboxKey) other;
    return identity.equals(that.identity);
  }

  @Override
  public int hashCode() {
    return identity.hashCode();
  }

  @Override
  public String toString() {
    return "SandboxKey(" + id + ")";
  }
}
