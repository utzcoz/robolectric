package org.robolectric.runner.common;

import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertThrows;
import static org.robolectric.runner.common.TestProperties.testProperties;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.ResourcesMode;
import org.robolectric.config.AndroidConfigurer;
import org.robolectric.interceptors.AndroidInterceptors;
import org.robolectric.internal.AndroidSandbox;
import org.robolectric.internal.DefaultInjector;
import org.robolectric.internal.SandboxManager;
import org.robolectric.internal.bytecode.InstrumentationConfiguration;
import org.robolectric.internal.bytecode.Interceptors;
import org.robolectric.internal.bytecode.SandboxConfig;
import org.robolectric.pluginapi.Sdk;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;
import org.robolectric.plugins.SdkCollection;
import org.robolectric.util.inject.Injector;

@RunWith(JUnit4.class)
public class RobolectricSandboxTest {
  private static final Config SDK_34 = new Config.Builder().setSdk(34).build();
  private static RobolectricSession session;

  @BeforeClass
  public static void createSession() {
    session = RobolectricSession.builder().properties(testProperties()).build();
  }

  @AfterClass
  public static void closeSession() {
    session.close();
  }

  @Test
  public void prepare_configuresSandboxBeforeOpeningEnvironment() throws Exception {
    Configuration nativeConfig = session.plan(SDK_34, GraphicsMode.Mode.NATIVE).get(0);

    try (RobolectricSandbox sandbox = session.lease(nativeConfig)) {
      sandbox.prepare(nativeConfig);

      assertThat(readGraphicsMode(sandbox)).isEqualTo("NATIVE");
    }
  }

  @Test
  public void lease_opensSequentialEnvironmentsInSameSandbox() throws Exception {
    Configuration configuration = session.plan(SDK_34).get(0);

    try (RobolectricSandbox sandbox = session.lease(configuration)) {
      int firstApp;
      try (RobolectricEnvironment first = sandbox.open(configuration)) {
        assertThat(first.classLoader()).isSameInstanceAs(sandbox.classLoader());
        firstApp = AndroidProbe.read(first, "applicationIdentity");
      }

      try (RobolectricEnvironment second = sandbox.open(configuration)) {
        assertThat(second.classLoader()).isSameInstanceAs(sandbox.classLoader());
        assertThat(AndroidProbe.<Integer>read(second, "applicationIdentity"))
            .isNotEqualTo(firstApp);
      }
    }
  }

  @Test
  public void lease_rejectsSecondConcurrentEnvironmentInSameSandbox() {
    Configuration configuration = session.plan(SDK_34).get(0);

    try (RobolectricSandbox sandbox = session.lease(configuration);
        RobolectricEnvironment ignored = sandbox.open(configuration)) {
      assertThrows(IllegalStateException.class, () -> sandbox.open(configuration));
      assertThrows(IllegalStateException.class, () -> sandbox.prepare(configuration));
    }
  }

  @Test
  public void lease_rejectsMismatchedConfiguration() {
    Configuration legacy = session.plan(SDK_34, GraphicsMode.Mode.LEGACY).get(0);
    Configuration nativeMode = session.plan(SDK_34, GraphicsMode.Mode.NATIVE).get(0);

    try (RobolectricSandbox sandbox = session.lease(legacy)) {
      assertThrows(IllegalArgumentException.class, () -> sandbox.prepare(nativeMode));
      assertThrows(IllegalArgumentException.class, () -> sandbox.open(nativeMode));
    }
  }

  @Test
  public void sandboxKey_stableAcrossSessionsAndSensitiveToModesAndSandboxConfig()
      throws Exception {
    Configuration nativeA = session.plan(SDK_34, GraphicsMode.Mode.NATIVE).get(0);
    Configuration legacy = session.plan(SDK_34, GraphicsMode.Mode.LEGACY).get(0);
    SandboxKey nativeKey = session.sandboxKey(nativeA);
    SandboxKey legacyKey = session.sandboxKey(legacy);

    assertThat(nativeKey).isNotEqualTo(legacyKey);
    assertThat(nativeKey.id()).matches("34-[0-9a-f]{8}");

    try (RobolectricSession other =
        RobolectricSession.builder().properties(testProperties()).build()) {
      SandboxKey otherNativeKey =
          other.sandboxKey(other.plan(SDK_34, GraphicsMode.Mode.NATIVE).get(0));
      assertThat(otherNativeKey).isEqualTo(nativeKey);
      assertThat(otherNativeKey.id()).isEqualTo(nativeKey.id());
    }

    SandboxKey classKey = session.sandboxKey(session.plan(Instrumenting.class, null).get(0));
    SandboxKey methodKey =
        session.sandboxKey(
            session.plan(Instrumenting.class, Instrumenting.class.getMethod("more")).get(0));
    assertThat(instrumentedPackages(classKey)).contains("org.robolectric.runner.common.shared.");
    assertThat(instrumentedPackages(methodKey))
        .containsAtLeast(
            "org.robolectric.runner.common.shared.", "org.robolectric.runner.common.more.");
  }

  @Test
  public void mainThreadExecutor_runsOnSandboxMainThreadAndRejectsAfterClose() throws Exception {
    Configuration configuration = session.plan(SDK_34).get(0);
    RobolectricSandbox sandbox = session.lease(configuration);
    Thread mainThread = sandbox.run(Thread::currentThread);

    Thread executionThread =
        CompletableFuture.supplyAsync(Thread::currentThread, sandbox.mainThreadExecutor())
            .get(5, SECONDS);
    assertThat(executionThread).isSameInstanceAs(mainThread);

    sandbox.close();
    assertThrows(
        RejectedExecutionException.class, () -> sandbox.mainThreadExecutor().execute(() -> {}));
  }

  @Test
  public void shareSandboxes_sharesSandboxWithDefaultInjectorSandboxManager() {
    Injector defaultInjector = DefaultInjector.get();
    SandboxManager manager = defaultInjector.getInstance(SandboxManager.class);
    Sdk sdk = defaultInjector.getInstance(SdkCollection.class).getSdk(34);

    try (RobolectricSession first = sharingSession();
        RobolectricSession second = sharingSession()) {
      Configuration configuration = first.plan(Sdk34.class, null).get(0);
      try (RobolectricSandbox firstLease = first.lease(configuration);
          RobolectricSandbox secondLease = second.lease(second.plan(Sdk34.class, null).get(0))) {
        assertThat(secondLease.classLoader()).isSameInstanceAs(firstLease.classLoader());

        AndroidSandbox runnerSandbox =
            manager.getAndroidSandbox(
                runnerInstrumentation(defaultInjector.getInstance(AndroidConfigurer.class)),
                sdk,
                configuration.get(ResourcesMode.Mode.class),
                configuration.get(LooperMode.Mode.class),
                configuration.get(GraphicsMode.Mode.class));
        assertThat(runnerSandbox.getRobolectricClassLoader())
            .isSameInstanceAs(firstLease.classLoader());
      }
    }
  }

  @Test
  public void shareSandboxes_rejectsCustomSharedPackages() {
    assertThrows(
        IllegalStateException.class,
        () ->
            RobolectricSession.builder()
                .properties(testProperties())
                .shareSandboxes()
                .sharePackage("org.robolectric.runner.common.shared.")
                .build());
  }

  @Test
  public void closingSession_closesActiveLeasesAndEnvironments() {
    RobolectricSession ownSession =
        RobolectricSession.builder().properties(testProperties()).build();
    Configuration configuration = ownSession.plan(SDK_34).get(0);
    RobolectricSandbox sandbox = ownSession.lease(configuration);
    RobolectricEnvironment environment = sandbox.open(configuration);

    ownSession.close();

    assertThrows(IllegalStateException.class, () -> environment.run(() -> 0));
    assertThrows(IllegalStateException.class, () -> sandbox.run(() -> 0));
  }

  private static RobolectricSession sharingSession() {
    return RobolectricSession.builder().properties(testProperties()).shareSandboxes().build();
  }

  private static String readGraphicsMode(RobolectricSandbox sandbox) throws Exception {
    return sandbox.run(() -> {
      Class<?> probeClass = sandbox.loadClass(AndroidProbe.class);
      Object probe = probeClass.getDeclaredConstructor().newInstance();
      return (String) probeClass.getMethod("graphicsMode").invoke(probe);
    });
  }

  private static Collection<String> instrumentedPackages(SandboxKey key) {
    return new InstrumentationConfiguration.Builder(key.identity().instrumentation())
        .instrumentedPackages;
  }

  private static InstrumentationConfiguration runnerInstrumentation(AndroidConfigurer configurer) {
    InstrumentationConfiguration.Builder builder = InstrumentationConfiguration.newBuilder();
    configurer.configure(builder, new Interceptors(AndroidInterceptors.all()));
    configurer.withConfig(builder, new Config.Builder().setSdk(34).build());
    return builder.build();
  }

  @Config(sdk = 34)
  public static class Sdk34 {
    @Config(qualifiers = "land")
    public void land() {}
  }

  @Config(sdk = 34)
  @SandboxConfig(instrumentedPackages = {"org.robolectric.runner.common.shared."})
  public static class Instrumenting {
    @SandboxConfig(instrumentedPackages = {"org.robolectric.runner.common.more."})
    public void more() {}
  }
}
