package org.robolectric.runner.common;

import java.security.SecureRandom;

/**
 * One-time JVM-wide setup matching {@code RobolectricTestRunner} and {@code RobolectricRuntime}.
 */
final class JvmSetup {
  private static volatile boolean initialized;

  static void ensureInitialized() {
    if (initialized) {
      return;
    }
    synchronized (JvmSetup.class) {
      if (initialized) {
        return;
      }
      // Starts the Poller SunPKCS11-Darwin thread early, outside of any sandbox.
      SecureRandom unused = new SecureRandom();
      // Fixes AWT-backed graphics shadows when using X11 forwarding.
      System.setProperty("java.awt.headless", "true");
      // Fixes a performance regression caused by RSA modulus validation in Bouncy Castle 1.71.
      System.setProperty("org.bouncycastle.rsa.max_mr_tests", "0");
      initialized = true;
    }
  }

  private JvmSetup() {}
}
