package org.robolectric.runner.common;

import java.util.Objects;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.ResourcesMode;
import org.robolectric.internal.AndroidSandbox;
import org.robolectric.internal.SandboxManager;
import org.robolectric.internal.bytecode.InstrumentationConfiguration;
import org.robolectric.pluginapi.Sdk;
import org.robolectric.plugins.SdkCollection;

/** Value key defining sandbox compatibility, matching {@link SandboxManager}. */
final class SandboxIdentity {
  private final InstrumentationConfiguration instrumentation;
  private final Sdk sdk;
  private final ResourcesMode.Mode resourcesMode;
  private final LooperMode.Mode looperMode;
  private final GraphicsMode.Mode graphicsMode;

  SandboxIdentity(
      InstrumentationConfiguration instrumentation,
      Sdk sdk,
      ResourcesMode.Mode resourcesMode,
      LooperMode.Mode looperMode,
      GraphicsMode.Mode graphicsMode) {
    this.instrumentation = instrumentation;
    this.sdk = sdk;
    this.resourcesMode = resourcesMode;
    this.looperMode = looperMode;
    this.graphicsMode = graphicsMode;
  }

  InstrumentationConfiguration instrumentation() {
    return instrumentation;
  }

  Sdk sdk() {
    return sdk;
  }

  ResourcesMode.Mode resourcesMode() {
    return resourcesMode;
  }

  LooperMode.Mode looperMode() {
    return looperMode;
  }

  GraphicsMode.Mode graphicsMode() {
    return graphicsMode;
  }

  AndroidSandbox build(SandboxManager.SandboxBuilder builder, SdkCollection sdks) {
    return builder.build(instrumentation, sdk, sdks.getMaxSupportedSdk(), resourcesMode);
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof SandboxIdentity)) {
      return false;
    }
    SandboxIdentity that = (SandboxIdentity) other;
    return resourcesMode == that.resourcesMode
        && looperMode == that.looperMode
        && graphicsMode == that.graphicsMode
        && Objects.equals(sdk, that.sdk)
        && Objects.equals(instrumentation, that.instrumentation);
  }

  @Override
  public int hashCode() {
    return Objects.hash(instrumentation, sdk, resourcesMode, looperMode, graphicsMode);
  }
}
