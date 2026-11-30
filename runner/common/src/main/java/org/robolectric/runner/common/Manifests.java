package org.robolectric.runner.common;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.annotation.Nullable;
import org.robolectric.annotation.Config;
import org.robolectric.internal.DefaultManifestFactory;
import org.robolectric.internal.ManifestFactory;
import org.robolectric.internal.ManifestIdentifier;
import org.robolectric.manifest.AndroidManifest;

/** Resolves and caches {@link AndroidManifest} instances for planned configurations. */
final class Manifests {
  @Nullable private final Properties explicitProperties;
  private ManifestFactory factory;
  private final Map<ManifestIdentifier, AndroidManifest> manifests = new HashMap<>();

  Manifests(@Nullable Properties explicitProperties) {
    this.explicitProperties = explicitProperties;
  }

  synchronized AndroidManifest get(Config config) {
    ManifestIdentifier identifier = factory().identify(config);
    return manifests.computeIfAbsent(identifier, Manifests::create);
  }

  private ManifestFactory factory() {
    if (factory == null) {
      Properties properties =
          explicitProperties != null ? explicitProperties : loadBuildSystemApiProperties();
      factory = new DefaultManifestFactory(properties);
    }
    return factory;
  }

  private static Properties loadBuildSystemApiProperties() {
    Properties properties = new Properties();
    try (InputStream in =
        Manifests.class.getResourceAsStream("/com/android/tools/test_config.properties")) {
      if (in != null) {
        properties.load(in);
      }
    } catch (IOException e) {
      // Match RobolectricTestRunner: fall back to default manifest resolution.
    }
    return properties;
  }

  private static AndroidManifest create(ManifestIdentifier identifier) {
    List<AndroidManifest> libraries = new ArrayList<>();
    for (ManifestIdentifier library : identifier.getLibraries()) {
      libraries.add(create(library));
    }
    return new AndroidManifest(
        identifier.getManifestFile(),
        identifier.getResDir(),
        identifier.getAssetDir(),
        libraries,
        identifier.getPackageName(),
        identifier.getApkFile(),
        identifier.getSplitApkFiles());
  }
}
