package org.robolectric.runner.common;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.robolectric.annotation.Config;
import org.robolectric.manifest.AndroidManifest;
import org.robolectric.pluginapi.Sdk;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

/**
 * Planned configuration for a single Android environment (one SDK). Two instances are equal when
 * their environments are interchangeable.
 */
final class EnvironmentConfiguration implements Configuration {
  private final Sdk sdk;
  private final Map<Class<?>, Object> values;
  private final AndroidManifest manifest;
  private final String name;
  private final List<String> instrumentedPackages;
  private final List<Object> identity;

  EnvironmentConfiguration(
      Sdk sdk,
      Map<Class<?>, Object> values,
      AndroidManifest manifest,
      String name,
      List<String> instrumentedPackages) {
    this.sdk = sdk;
    this.values = values;
    this.manifest = manifest;
    this.name = name;
    this.instrumentedPackages = instrumentedPackages;
    Map<Class<?>, Object> comparableValues = new HashMap<>(values.size());
    for (Map.Entry<Class<?>, Object> entry : values.entrySet()) {
      Object value = entry.getValue();
      comparableValues.put(
          entry.getKey(), value instanceof Config ? configKey((Config) value) : value);
    }
    this.identity = List.of(comparableValues, instrumentedPackages);
  }

  Sdk sdk() {
    return sdk;
  }

  AndroidManifest manifest() {
    return manifest;
  }

  String name() {
    return name;
  }

  List<String> instrumentedPackages() {
    return instrumentedPackages;
  }

  @Override
  @SuppressWarnings("unchecked")
  public <T> T get(Class<T> configClass) {
    return (T) values.get(configClass);
  }

  @Override
  public Collection<Class<?>> keySet() {
    return values.keySet();
  }

  @Override
  public Map<Class<?>, Object> map() {
    return values;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (!(other instanceof EnvironmentConfiguration)) {
      return false;
    }
    EnvironmentConfiguration that = (EnvironmentConfiguration) other;
    return Objects.equals(identity, that.identity);
  }

  @Override
  public int hashCode() {
    return identity.hashCode();
  }

  @Override
  public String toString() {
    return "Configuration(sdk=" + sdk.getApiLevel() + ", name=" + name + ")";
  }

  private static Map<String, Object> configKey(Config config) {
    Map<String, Object> key = new HashMap<>();
    for (Method method : Config.class.getDeclaredMethods()) {
      if (!method.isSynthetic() && method.getParameterCount() == 0) {
        try {
          key.put(method.getName(), comparable(method.invoke(config)));
        } catch (IllegalAccessException | InvocationTargetException e) {
          throw new IllegalStateException("Failed to inspect Config." + method.getName(), e);
        }
      }
    }
    return key;
  }

  private static Object comparable(Object value) {
    if (value != null && value.getClass().isArray()) {
      int length = Array.getLength(value);
      List<Object> elements = new ArrayList<>(length);
      for (int i = 0; i < length; i++) {
        elements.add(Array.get(value, i));
      }
      return elements;
    }
    return value;
  }
}
