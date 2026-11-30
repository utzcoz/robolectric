package org.robolectric.runner.common;

import java.util.Properties;
import javax.annotation.Nullable;
import org.robolectric.annotation.Config;
import org.robolectric.pluginapi.config.ConfigurationStrategy.Configuration;

final class TestProperties {
  static Properties testProperties() {
    return testProperties(null);
  }

  static Properties testProperties(@Nullable String enabledSdks) {
    Properties properties = new Properties();
    Properties system = System.getProperties();
    for (String name : system.stringPropertyNames()) {
      if (!"robolectric.enabledSdks".equals(name)) {
        properties.setProperty(name, system.getProperty(name));
      }
    }
    if (enabledSdks != null) {
      properties.setProperty("robolectric.enabledSdks", enabledSdks);
    }
    return properties;
  }

  static int apiLevel(Configuration configuration) {
    int[] sdks = configuration.get(Config.class).sdk();
    if (sdks.length != 1) {
      throw new AssertionError("Expected single SDK in " + configuration);
    }
    return sdks[0];
  }

  private TestProperties() {}
}
