package org.robolectric.runner.common;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.robolectric.annotation.Config;
import org.robolectric.internal.bytecode.SandboxConfig;
import org.robolectric.manifest.AndroidManifest;
import org.robolectric.pluginapi.Sdk;
import org.robolectric.pluginapi.SdkPicker;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;
import org.robolectric.util.inject.Injector;

/**
 * Plans environments by resolving Robolectric configuration and selecting supported SDKs without
 * initializing any sandbox.
 */
final class Planner {
  private static final int MAX_NAME_LENGTH = 120;
  private static final String ENABLED_SDKS = "robolectric.enabledSdks";
  private static final String TOOL_NAME = "RobolectricSession";
  private static final Pattern UNSAFE_NAME_CHARACTERS = Pattern.compile("[^a-zA-Z0-9.-]");

  private final Properties properties;
  private final SdkPicker sdkPicker;
  private final Configurations configurations;
  private final Manifests manifests;
  private volatile SdkPicker unrestrictedSdkPicker;

  Planner(Injector injector, Properties properties, @Nullable Properties manifestProperties) {
    this.properties = properties;
    this.sdkPicker = injector.getInstance(SdkPicker.class);
    this.configurations = new Configurations(injector);
    this.manifests = new Manifests(manifestProperties);
  }

  List<Configuration> plan(Class<?> testClass, @Nullable Method testMethod) {
    String name =
        testClass.getSimpleName() + (testMethod != null ? "_" + testMethod.getName() : "");
    Configuration configuration;
    try {
      configuration = configurations.get(testClass, testMethod);
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException("Failed to configure " + name + ": " + e.getMessage(), e);
    }
    return plan(configuration, name, sdkPicker, instrumentedPackages(testClass, testMethod));
  }

  List<Configuration> plan(Config config, List<Enum<?>> modes) {
    List<Configuration> planned =
        plan(
            configurations.with(config, modes),
            TOOL_NAME,
            unrestrictedSdkPicker(),
            Collections.emptyList());
    if (planned.isEmpty()) {
      int[] sdks = config.sdk();
      String selected = sdks.length == 0 ? "default" : Arrays.toString(sdks);
      throw new IllegalStateException(
          "No Android SDK is selected (sdk="
              + selected
              + "). It has to be known to Robolectric and supported by this JVM.");
    }
    return planned;
  }

  private List<Configuration> plan(
      Configuration configuration,
      String name,
      SdkPicker picker,
      List<String> instrumentedPackages) {
    AndroidManifest manifest = manifests.get(configuration.get(Config.class));
    List<Configuration> result = new ArrayList<>();
    String sanitizedName = sanitize(name);
    for (Sdk sdk : picker.selectSdks(configuration, manifest)) {
      if (sdk.isSupported()) {
        result.add(
            new EnvironmentConfiguration(
                sdk,
                configurations.forSdk(configuration, sdk.getApiLevel()),
                manifest,
                sanitizedName,
                instrumentedPackages));
      }
    }
    return Collections.unmodifiableList(result);
  }

  private SdkPicker unrestrictedSdkPicker() {
    SdkPicker picker = unrestrictedSdkPicker;
    if (picker == null) {
      synchronized (this) {
        picker = unrestrictedSdkPicker;
        if (picker == null) {
          Properties unrestricted = new Properties();
          for (String name : properties.stringPropertyNames()) {
            if (!ENABLED_SDKS.equals(name)) {
              unrestricted.setProperty(name, properties.getProperty(name));
            }
          }
          Injector injector = new Injector.Builder().bind(Properties.class, unrestricted).build();
          unrestrictedSdkPicker = picker = injector.getInstance(SdkPicker.class);
        }
      }
    }
    return picker;
  }

  private static List<String> instrumentedPackages(Class<?> testClass, @Nullable Method method) {
    SandboxConfig classConfig = null;
    for (Class<?> current = testClass; current != null; ) {
      classConfig = current.getAnnotation(SandboxConfig.class);
      if (classConfig != null) {
        break;
      }
      if (current.isMemberClass() && !Modifier.isStatic(current.getModifiers())) {
        current = current.getEnclosingClass();
      } else {
        current = null;
      }
    }
    SandboxConfig methodConfig = method != null ? method.getAnnotation(SandboxConfig.class) : null;
    if (classConfig == null && methodConfig == null) {
      return Collections.emptyList();
    }
    List<String> packages = new ArrayList<>();
    if (classConfig != null) {
      packages.addAll(Arrays.asList(classConfig.instrumentedPackages()));
    }
    if (methodConfig != null) {
      packages.addAll(Arrays.asList(methodConfig.instrumentedPackages()));
    }
    return Collections.unmodifiableList(packages);
  }

  private static String sanitize(String name) {
    String sanitized = UNSAFE_NAME_CHARACTERS.matcher(name).replaceAll("_");
    if (sanitized.length() > MAX_NAME_LENGTH) {
      return sanitized.substring(0, MAX_NAME_LENGTH);
    }
    return sanitized;
  }
}
