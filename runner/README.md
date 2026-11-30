# Robolectric runners

Experimental modules for running Robolectric outside `RobolectricTestRunner`
and JUnit 4/5 (for example from other test frameworks, REPLs, or preview
renderers). Use the same version for all Robolectric artifacts.

For JUnit Jupiter (JUnit 5/6), see the separate `:junit-platform` module.

| Module | Artifact | Purpose |
| ------ | -------- | ------- |
| `:runner:common` | `runner-common` | Framework-independent Java 11 API |

## Framework-independent API (`:runner:common`)

`:runner:common` targets Java 11 and has no dependency on JUnit 5, Kotest, or
the Kotlin standard library.

```java
try (RobolectricSession session = RobolectricSession.create()) {
  Configuration config = session.plan(testClass, testMethod).get(0);
  try (RobolectricEnvironment android = session.open(config)) {
    android.run(() -> android.loadClass(testClass));
  }
}
```

- Use `lease(configuration)` and `prepare(configuration)` before `open(...)`
  when class-level callbacks must run before application setup.
- For standalone tools (REPLs, preview renderers), open an environment directly
  from `Config.Builder` and mode overrides, pass `resourceApk(...)` or
  `manifestProperties(...)` when AGP's `test_config.properties` is absent, and
  call `android.reset()` to clear application state in place.
- For coroutine-native and asynchronous frameworks, use
  `mainThreadExecutor()` to dispatch work onto Android's main thread without
  blocking the caller.
- Call `RobolectricSession.builder().shareSandboxes()` to reuse sandboxes with
  `RobolectricTestRunner` and `:junit-platform` through Robolectric's shared
  `SandboxManager`.
