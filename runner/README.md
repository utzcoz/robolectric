# Robolectric runners

Experimental modules for running Robolectric outside `RobolectricTestRunner`
and JUnit 4/5 (for example from other test frameworks, REPLs, or preview
renderers). Use the same version for all Robolectric artifacts.

For JUnit Jupiter (JUnit 5/6), see the separate `:junit-platform` module.

| Module | Artifact | Purpose |
| ------ | -------- | ------- |
| `:runner:common` | `runner-common` | Framework-independent Java 11 API |
| `:runner:kotest` | `runner-kotest` | Kotest extension (Java 17, Kotlin 2.2+) |
| `:runner:kotest-gradle-plugin` | plugin `org.robolectric.kotest` | Android-aware Kotest spec discovery |

## Kotest (`:runner:kotest`)

```kotlin
dependencies {
  testImplementation("org.robolectric:runner-kotest:<robolectric-version>")
  testImplementation("io.kotest:kotest-runner-junit6:<kotest-version>")
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }
```

```kotlin
@ApplyExtension(RobolectricExtension::class)
@Config(sdk = [33, 34])
class MySpec : FunSpec({
  test("uses Android") {
    ApplicationProvider.getApplicationContext<Context>()
      .packageName.shouldNotBeEmpty()
  }
})
```

Use `org.robolectric.kotest.RobolectricExtension` or `RobolectricSpec`
(requires a no-arg constructor). Supports `IsolationMode.InstancePerRoot`,
`Dispatchers.Main`, and `coroutineTestScope = true`.

With Kotest's Gradle plugin, apply `org.robolectric.kotest`; other launchers
outside JUnit Platform can pass `runner-kotest` as `-javaagent`.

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
