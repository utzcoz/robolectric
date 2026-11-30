package org.robolectric.runner.common;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.config.ConfigurationRegistry;

/** Reads and mutates Android state inside a sandbox. Loaded by the sandbox class loader. */
public final class AndroidProbe {
  public int sdkInt() {
    return Build.VERSION.SDK_INT;
  }

  public int applicationIdentity() {
    return System.identityHashCode(RuntimeEnvironment.getApplication());
  }

  public String packageName() {
    return RuntimeEnvironment.getApplication().getPackageName();
  }

  public int targetSdkVersion() {
    return RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion;
  }

  public String qualifiers() {
    return RuntimeEnvironment.getQualifiers();
  }

  public String graphicsMode() {
    return ConfigurationRegistry.get(GraphicsMode.Mode.class).name();
  }

  public boolean isOnMainThread() {
    return Looper.getMainLooper().getThread() == Thread.currentThread();
  }

  public boolean postToMainLooper() {
    return new Handler(Looper.getMainLooper()).post(() -> {});
  }

  public void idleMainLooper() {
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }

  public boolean writePreference(String key, String value) {
    return RuntimeEnvironment.getApplication()
        .getSharedPreferences("probe", Context.MODE_PRIVATE)
        .edit()
        .putString(key, value)
        .commit();
  }

  public String readPreference(String key) {
    return RuntimeEnvironment.getApplication()
        .getSharedPreferences("probe", Context.MODE_PRIVATE)
        .getString(key, null);
  }

  @SuppressWarnings("unchecked")
  static <T> T read(RobolectricEnvironment environment, String methodName) throws Exception {
    return environment.run(() -> {
      Class<?> probeClass = environment.loadClass(AndroidProbe.class);
      Object probe = probeClass.getDeclaredConstructor().newInstance();
      return (T) probeClass.getMethod(methodName).invoke(probe);
    });
  }

  static void call(
      RobolectricEnvironment environment, String methodName, Class<?>[] paramTypes, Object... args)
      throws Exception {
    environment.run(() -> {
      Class<?> probeClass = environment.loadClass(AndroidProbe.class);
      Object probe = probeClass.getDeclaredConstructor().newInstance();
      probeClass.getMethod(methodName, paramTypes).invoke(probe, args);
      return null;
    });
  }

  @SuppressWarnings("unchecked")
  static <T> T callWithResult(
      RobolectricEnvironment environment, String methodName, Class<?>[] paramTypes, Object... args)
      throws Exception {
    return environment.run(() -> {
      Class<?> probeClass = environment.loadClass(AndroidProbe.class);
      Object probe = probeClass.getDeclaredConstructor().newInstance();
      return (T) probeClass.getMethod(methodName, paramTypes).invoke(probe, args);
    });
  }
}
