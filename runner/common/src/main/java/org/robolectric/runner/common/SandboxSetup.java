package org.robolectric.runner.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.robolectric.android.AndroidSdkShadowMatcher;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.ResourcesMode;
import org.robolectric.config.AndroidConfigurer;
import org.robolectric.interceptors.AndroidInterceptors;
import org.robolectric.internal.AndroidSandbox;
import org.robolectric.internal.bytecode.ClassHandlerBuilder;
import org.robolectric.internal.bytecode.InstrumentationConfiguration;
import org.robolectric.internal.bytecode.Interceptors;
import org.robolectric.internal.bytecode.MethodRef;
import org.robolectric.internal.bytecode.ShadowInfo;
import org.robolectric.internal.bytecode.ShadowMap;
import org.robolectric.internal.bytecode.ShadowProviders;
import org.robolectric.pluginapi.MethodHandleDecorator;
import org.robolectric.util.inject.Injector;

/**
 * Computes {@link SandboxKey}s and configures {@link AndroidSandbox} instances identically to
 * {@code RobolectricTestRunner}.
 */
final class SandboxSetup {
  private static final int ID_HASH_LENGTH = 8;

  private final AndroidConfigurer androidConfigurer;
  private final ShadowProviders shadowProviders;
  private final ClassHandlerBuilder classHandlerBuilder;
  private final List<MethodHandleDecorator> methodHandleDecorators;
  private final Interceptors interceptors;
  private final List<String> sharedPackages;

  SandboxSetup(Injector injector, List<String> sharedPackages) {
    this.androidConfigurer = injector.getInstance(AndroidConfigurer.class);
    this.shadowProviders = injector.getInstance(ShadowProviders.class);
    this.classHandlerBuilder = injector.getInstance(ClassHandlerBuilder.class);
    this.methodHandleDecorators =
        Arrays.asList(injector.getInstance(MethodHandleDecorator[].class));
    this.interceptors = new Interceptors(AndroidInterceptors.all());
    this.sharedPackages = sharedPackages;
  }

  SandboxKey key(EnvironmentConfiguration configuration) {
    SandboxIdentity identity =
        new SandboxIdentity(
            instrumentation(configuration),
            configuration.sdk(),
            configuration.get(ResourcesMode.Mode.class),
            configuration.get(LooperMode.Mode.class),
            configuration.get(GraphicsMode.Mode.class));
    return new SandboxKey(identity, id(identity));
  }

  void configure(AndroidSandbox sandbox, EnvironmentConfiguration configuration) {
    Config config = configuration.get(Config.class);
    sandbox.updateConfigurationRegistry(configuration);
    ShadowMap.Builder shadowMapBuilder = shadowProviders.getBaseShadowMap().newBuilder();
    Class<?>[] extraShadows = config.shadows();
    if (extraShadows.length > 0) {
      shadowMapBuilder.addShadowClasses(extraShadows);
    }
    ShadowMap shadowMap = shadowMapBuilder.build();
    sandbox.replaceShadowMap(shadowMap);
    sandbox.configure(
        classHandlerBuilder.build(
            shadowMap,
            new AndroidSdkShadowMatcher(configuration.sdk().getApiLevel()),
            interceptors,
            methodHandleDecorators),
        interceptors);
  }

  private InstrumentationConfiguration instrumentation(EnvironmentConfiguration configuration) {
    InstrumentationConfiguration.Builder builder = InstrumentationConfiguration.newBuilder();
    String customPackages = System.getProperty("org.robolectric.packagesToNotAcquire", "");
    for (String pkg : customPackages.split(",", -1)) {
      if (!pkg.isEmpty()) {
        builder.doNotAcquirePackage(pkg);
      }
    }
    for (String pkg : sharedPackages) {
      if (!pkg.isEmpty()) {
        builder.doNotAcquirePackage(pkg);
      }
    }
    String classesToNotInstrument =
        System.getProperty("org.robolectric.classesToNotInstrumentRegex", "");
    if (!classesToNotInstrument.isEmpty()) {
      builder.setDoNotInstrumentClassRegex(classesToNotInstrument);
    }
    Config config = configuration.get(Config.class);
    for (Class<?> shadowClass : config.shadows()) {
      ShadowInfo shadowInfo = ShadowMap.obtainShadowInfo(shadowClass);
      builder.addInstrumentedClass(shadowInfo.shadowedClassName);
    }
    for (String pkg : configuration.instrumentedPackages()) {
      builder.addInstrumentedPackage(pkg);
    }
    androidConfigurer.configure(builder, interceptors);
    androidConfigurer.withConfig(builder, config);
    return builder.build();
  }

  private static String id(SandboxIdentity identity) {
    InstrumentationConfiguration.Builder instrumentation =
        new InstrumentationConfiguration.Builder(identity.instrumentation());
    List<String> translations = new ArrayList<>();
    for (Map.Entry<String, String> entry : instrumentation.classNameTranslations.entrySet()) {
      translations.add(entry.getKey() + "=" + entry.getValue());
    }
    Collections.sort(translations);

    List<String> intercepted = new ArrayList<>();
    for (MethodRef methodRef : instrumentation.interceptedMethods) {
      intercepted.add(methodRef.className + "#" + methodRef.methodName);
    }
    Collections.sort(intercepted);

    String description =
        String.join(
            "\n",
            identity.resourcesMode().name(),
            identity.looperMode().name(),
            identity.graphicsMode().name(),
            sorted(instrumentation.instrumentedPackages).toString(),
            sorted(instrumentation.instrumentedClasses).toString(),
            sorted(instrumentation.classesToNotAcquire).toString(),
            translations.toString(),
            intercepted.toString());

    byte[] digest = sha256(description);
    StringBuilder hex = new StringBuilder(ID_HASH_LENGTH);
    for (int i = 0; i < digest.length && hex.length() < ID_HASH_LENGTH; i++) {
      int value = digest[i] & 0xFF;
      hex.append(Character.forDigit(value >>> 4, 16));
      hex.append(Character.forDigit(value & 0x0F, 16));
    }
    return identity.sdk().getApiLevel() + "-" + hex.substring(0, ID_HASH_LENGTH);
  }

  private static List<String> sorted(Collection<String> values) {
    List<String> copy = new ArrayList<>(values);
    Collections.sort(copy);
    return copy;
  }

  private static byte[] sha256(String input) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError("SHA-256 must be available", e);
    }
  }
}
