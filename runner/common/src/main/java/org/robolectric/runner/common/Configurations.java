package org.robolectric.runner.common;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.robolectric.annotation.Config;
import org.robolectric.pluginapi.config.ConfigurationStrategy;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;
import org.robolectric.pluginapi.config.Configurer;
import org.robolectric.plugins.HierarchicalConfigurationStrategy.ConfigurationImpl;
import org.robolectric.util.inject.Injector;

/**
 * Resolves test and standalone configurations with Robolectric's {@link ConfigurationStrategy}.
 * Non-static inner classes inherit configuration from their enclosing class unless overridden.
 */
final class Configurations {
  private static final Method CLASS_LEVEL_METHOD;

  static {
    try {
      CLASS_LEVEL_METHOD = Anchor.class.getDeclaredMethod("robolectricClassLevelEnvironment");
    } catch (NoSuchMethodException e) {
      throw new AssertionError(e);
    }
  }

  private final ConfigurationStrategy strategy;
  private final Configurer<?>[] configurers;

  Configurations(Injector injector) {
    this.strategy = injector.getInstance(ConfigurationStrategy.class);
    this.configurers = injector.getInstance(Configurer[].class);
  }

  /** Returns the configuration of a test, or of its class if {@code method} is {@code null}. */
  synchronized Configuration get(Class<?> testClass, @Nullable Method method) {
    Configuration own = strategy.getConfig(testClass, method != null ? method : CLASS_LEVEL_METHOD);
    if (!testClass.isMemberClass() || Modifier.isStatic(testClass.getModifiers())) {
      return own;
    }
    Configuration inherited = get(testClass.getEnclosingClass(), null);
    ConfigurationImpl configuration = new ConfigurationImpl();
    for (Configurer<?> configurer : configurers) {
      overlay(configurer, inherited, testClass, method, configuration);
    }
    return configuration;
  }

  /**
   * Returns Robolectric's global configuration overlaid with {@code config} and the given mode
   * enums (such as {@code GraphicsMode.Mode.NATIVE}).
   */
  Configuration with(Config config, List<Enum<?>> modes) {
    Configuration global = get(Anchor.class, null);
    ConfigurationImpl configuration = new ConfigurationImpl();
    configuration.map().putAll(global.map());
    for (Enum<?> mode : modes) {
      if (mode == null) {
        throw new IllegalArgumentException("Mode enum must not be null");
      }
      Class<?> type = mode.getDeclaringClass();
      if (!global.keySet().contains(type)) {
        throw new IllegalArgumentException(type.getName() + " is not a mode of Robolectric");
      }
      configuration.map().put(type, mode);
    }
    configuration.put(
        Config.class, new Config.Builder(global.get(Config.class)).overlay(config).build());
    return configuration;
  }

  /** Returns configuration values pinned to a single Android API level. */
  Map<Class<?>, Object> forSdk(Configuration configuration, int apiLevel) {
    Config singleSdk =
        new Config.Builder(configuration.get(Config.class))
            .setSdk(apiLevel)
            .setMinSdk(-1)
            .setMaxSdk(-1)
            .build();
    Map<Class<?>, Object> values = new HashMap<>(configuration.map());
    values.put(Config.class, singleSdk);
    return Collections.unmodifiableMap(values);
  }

  @SuppressWarnings("unchecked")
  private <T> void overlay(
      Configurer<T> configurer,
      Configuration inherited,
      Class<?> testClass,
      @Nullable Method method,
      ConfigurationImpl configuration) {
    List<Class<?>> hierarchy = new ArrayList<>();
    for (Class<?> current = testClass;
        current != null && current != Object.class;
        current = current.getSuperclass()) {
      hierarchy.add(current);
    }
    Collections.reverse(hierarchy);

    T own = null;
    for (Class<?> type : hierarchy) {
      own = merge(configurer, own, configurer.getConfigFor(type));
    }
    if (method != null) {
      own = merge(configurer, own, configurer.getConfigFor(method));
    }
    T merged = merge(configurer, inherited.get(configurer.getConfigClass()), own);
    if (merged != null) {
      configuration.put(configurer.getConfigClass(), merged);
    }
  }

  @Nullable
  private <T> T merge(Configurer<T> configurer, @Nullable T parent, @Nullable T child) {
    if (child == null) {
      return parent;
    }
    if (parent == null) {
      return child;
    }
    return configurer.merge(parent, child);
  }

  /** Unconfigured anchor class whose method stands in for "no test method". */
  private static final class Anchor {
    @SuppressWarnings("unused")
    void robolectricClassLevelEnvironment() {}
  }
}
