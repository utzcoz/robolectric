package org.robolectric.runner.common;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.robolectric.runner.common.TestProperties.apiLevel;
import static org.robolectric.runner.common.TestProperties.testProperties;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Collectors;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;
import org.robolectric.plugins.HierarchicalConfigurationStrategy.ConfigurationImpl;
import org.robolectric.runner.common.shared.SharedType;

@RunWith(JUnit4.class)
public class RobolectricSessionTest {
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
  public void plan_returnsSdkConfiguredOnClass() {
    List<Configuration> configurations = session.plan(Sdk34.class, null);

    assertThat(apiLevels(configurations)).containsExactly(34);
  }

  @Test
  public void plan_returnsOneEnvironmentPerSdkLowestFirst() throws Exception {
    List<Configuration> configurations =
        session.plan(Sdk34.class, method(Sdk34.class, "onTwoSdks"));

    assertThat(apiLevels(configurations)).containsExactly(33, 34).inOrder();
  }

  @Test
  public void plan_forClassIgnoresMethodConfiguration() {
    List<Configuration> configurations = session.plan(OnlyMethodsConfigured.class, null);

    assertThat(configurations).hasSize(1);
    assertThat(apiLevel(configurations.get(0))).isNotEqualTo(33);
  }

  @Test
  public void enabledSdks_limitsTestPlanningButNotStandaloneConfig() throws Exception {
    try (RobolectricSession filtered =
        RobolectricSession.builder().properties(testProperties("33")).build()) {
      assertThat(filtered.plan(Sdk34.class, null)).isEmpty();
      assertThat(apiLevels(filtered.plan(Sdk34.class, method(Sdk34.class, "onTwoSdks"))))
          .containsExactly(33);
      assertThat(apiLevel(filtered.plan(new Config.Builder().setSdk(34).build()).get(0)))
          .isEqualTo(34);
    }
  }

  @Test
  public void plannedConfigurations_equalWhenInterchangeable() throws Exception {
    Configuration classSpec = session.plan(Sdk34.class, null).get(0);
    Configuration plainMethodSpec = session.plan(Sdk34.class, method(Sdk34.class, "plain")).get(0);
    List<Configuration> twoSdkSpecs = session.plan(Sdk34.class, method(Sdk34.class, "onTwoSdks"));
    Configuration landscapeSpec =
        session.plan(Sdk34.class, method(Sdk34.class, "landscape")).get(0);

    assertThat(plainMethodSpec).isEqualTo(classSpec);
    assertThat(plainMethodSpec.hashCode()).isEqualTo(classSpec.hashCode());
    assertThat(twoSdkSpecs.get(1)).isEqualTo(classSpec);
    assertThat(twoSdkSpecs.get(0)).isNotEqualTo(classSpec);
    assertThat(landscapeSpec).isNotEqualTo(classSpec);
  }

  @Test
  public void standaloneConfig_setsSdkQualifiersAndModes() throws Exception {
    Config config = new Config.Builder().setSdk(34).setQualifiers("w960dp-h600dp-land").build();

    try (RobolectricEnvironment android = session.open(config, GraphicsMode.Mode.NATIVE)) {
      assertThat(apiLevel(android.configuration())).isEqualTo(34);
      assertThat(AndroidProbe.<Integer>read(android, "sdkInt")).isEqualTo(34);
      assertThat(AndroidProbe.<String>read(android, "qualifiers")).contains("w960dp-h600dp");
      assertThat(AndroidProbe.<String>read(android, "graphicsMode")).isEqualTo("NATIVE");
    }
  }

  @Test
  public void standaloneConfig_withoutSdkUsesDefaultSdk() throws Exception {
    List<Configuration> planned = session.plan(new Config.Builder().build());
    assertThat(planned).hasSize(1);

    try (RobolectricEnvironment android = session.open(planned.get(0))) {
      assertThat(AndroidProbe.<Integer>read(android, "sdkInt"))
          .isEqualTo(apiLevel(android.configuration()));
    }
  }

  @Test
  public void openConfig_rejectsMultipleSdks() {
    Config twoSdks = new Config.Builder().setSdk(33, 34).build();

    assertThrows(IllegalArgumentException.class, () -> session.open(twoSdks));
  }

  @Test
  public void planConfig_rejectsUnknownModeAndUnsupportedSdk() {
    assertThrows(
        IllegalArgumentException.class,
        () -> session.plan(new Config.Builder().setSdk(34).build(), NotAMode.VALUE));
    assertThrows(
        IllegalStateException.class, () -> session.plan(new Config.Builder().setSdk(1).build()));
  }

  @Test
  public void open_rejectsUnplannedConfiguration() {
    assertThrows(IllegalArgumentException.class, () -> session.open(new ConfigurationImpl()));
  }

  @Test
  public void manifestProperties_loadsExplicitManifest() throws Exception {
    Path manifestFile = Files.createTempFile("robolectric-session-manifest", ".xml");
    try {
      Files.writeString(
          manifestFile,
          "<manifest package=\"org.example.customrepl\">"
              + "<uses-sdk android:minSdkVersion=\"26\" android:targetSdkVersion=\"33\"/>"
              + "</manifest>",
          StandardCharsets.UTF_8);
      Properties manifestProps = new Properties();
      manifestProps.setProperty(
          "android_merged_manifest", manifestFile.toAbsolutePath().toString());

      try (RobolectricSession custom =
              RobolectricSession.builder()
                  .properties(testProperties())
                  .manifestProperties(manifestProps)
                  .build();
          RobolectricEnvironment android = custom.open(new Config.Builder().build())) {
        assertThat(apiLevel(android.configuration())).isEqualTo(33);
        assertThat(AndroidProbe.<Integer>read(android, "targetSdkVersion")).isEqualTo(33);
      }
    } finally {
      Files.deleteIfExists(manifestFile);
    }
  }

  @Test
  public void resourceApk_configuresManifestApkFile() {
    Path apkPath = Path.of("nonexistent-app-resources.apk");
    try (RobolectricSession custom =
        RobolectricSession.builder().properties(testProperties()).resourceApk(apkPath).build()) {
      EnvironmentConfiguration planned =
          (EnvironmentConfiguration) custom.plan(new Config.Builder().setSdk(34).build()).get(0);
      assertThat(planned.manifest().getApkFile()).isEqualTo(apkPath.toAbsolutePath());
    }
  }

  @Test
  public void innerClass_inheritsEnclosingConfigurationUnlessOverridden() throws Exception {
    assertThat(apiLevels(session.plan(Sdk34.Inner.class, null))).containsExactly(34);
    assertThat(apiLevels(session.plan(Sdk34.ConfiguredInner.class, null))).containsExactly(33);
    assertThat(
            apiLevels(
                session.plan(
                    Sdk34.ConfiguredInner.class, method(Sdk34.ConfiguredInner.class, "onSdk34"))))
        .containsExactly(34);

    int defaultSdk = apiLevel(session.plan(OnlyMethodsConfigured.class, null).get(0));
    assertThat(apiLevels(session.plan(Sdk33.StaticNested.class, null))).containsExactly(defaultSdk);
  }

  @Test
  public void sharePackage_keepsPackageOnHostClassLoader() {
    try (RobolectricSession sharing =
            RobolectricSession.builder()
                .properties(testProperties())
                .sharePackage("org.robolectric.runner.common.shared.")
                .build();
        RobolectricEnvironment environment = sharing.open(sharing.plan(Sdk34.class, null).get(0))) {
      assertThat(environment.loadClass(SharedType.class)).isSameInstanceAs(SharedType.class);
      assertThat(environment.loadClass(AndroidProbe.class)).isNotSameInstanceAs(AndroidProbe.class);
    }
  }

  @Test
  public void listener_notifiedOnOpenAndClose() {
    List<String> events = new ArrayList<>();
    RobolectricSessionListener listener =
        new RobolectricSessionListener() {
          @Override
          public void environmentOpened(
              Configuration configuration, boolean sandboxCreated, Duration duration) {
            events.add(
                "opened sdk=" + apiLevel(configuration) + " sandboxCreated=" + sandboxCreated);
            assertThat(duration).isGreaterThan(Duration.ZERO);
          }

          @Override
          public void environmentClosed(Configuration configuration, Duration duration) {
            events.add("closed sdk=" + apiLevel(configuration));
          }
        };

    try (RobolectricSession observed =
        RobolectricSession.builder().properties(testProperties()).listener(listener).build()) {
      Configuration configuration = observed.plan(Sdk34.class, null).get(0);
      observed.open(configuration).close();
      observed.open(configuration).close();
    }

    assertThat(events)
        .containsExactly(
            "opened sdk=34 sandboxCreated=true",
            "closed sdk=34",
            "opened sdk=34 sandboxCreated=false",
            "closed sdk=34")
        .inOrder();
  }

  @Test
  public void overlappingEnvironments_preserveAndRestoreDefaultLocale() throws Exception {
    Locale jvmLocale = Locale.getDefault();
    try (RobolectricSession ownSession =
        RobolectricSession.builder().properties(testProperties()).build()) {
      RobolectricEnvironment french =
          ownSession.open(ownSession.plan(Sdk34.class, method(Sdk34.class, "french")).get(0));
      RobolectricEnvironment english = ownSession.open(ownSession.plan(Sdk33.class, null).get(0));
      assertThat(Locale.getDefault().getLanguage()).isEqualTo("en");

      english.close();
      assertThat(Locale.getDefault().getLanguage()).isEqualTo("fr");

      french.close();
      assertThat(Locale.getDefault()).isEqualTo(jvmLocale);
      ownSession.open(ownSession.plan(Sdk33.class, null).get(0)).close();
    }

    assertThat(Locale.getDefault()).isEqualTo(jvmLocale);
  }

  @Test
  public void close_closesOpenEnvironmentsAndRejectsNewOperations() {
    RobolectricSession ownSession =
        RobolectricSession.builder().properties(testProperties()).build();
    RobolectricEnvironment environment = ownSession.open(ownSession.plan(Sdk34.class, null).get(0));

    ownSession.close();
    ownSession.close();

    assertThrows(IllegalStateException.class, () -> environment.run(() -> 0));
    assertThrows(IllegalStateException.class, () -> ownSession.plan(Sdk34.class, null));
  }

  private static List<Integer> apiLevels(List<Configuration> configurations) {
    return configurations.stream().map(TestProperties::apiLevel).collect(Collectors.toList());
  }

  private static Method method(Class<?> type, String name) throws NoSuchMethodException {
    return type.getMethod(name);
  }

  enum NotAMode {
    VALUE
  }

  @Config(sdk = 34)
  public static class Sdk34 {
    public void plain() {}

    @Config(sdk = {33, 34})
    public void onTwoSdks() {}

    @Config(qualifiers = "land")
    public void landscape() {}

    @Config(qualifiers = "fr")
    public void french() {}

    public class Inner {
      public void plain() {}
    }

    @Config(sdk = 33)
    public class ConfiguredInner {
      @Config(sdk = 34)
      public void onSdk34() {}
    }
  }

  @Config(sdk = 33)
  public static class Sdk33 {
    public static class StaticNested {}
  }

  public static class OnlyMethodsConfigured {
    @Config(sdk = 33)
    public void first() {}

    @Config(sdk = 33)
    public void second() {}
  }
}
