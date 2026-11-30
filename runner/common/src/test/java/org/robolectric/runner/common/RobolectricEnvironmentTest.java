package org.robolectric.runner.common;

import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertThrows;
import static org.robolectric.runner.common.TestProperties.testProperties;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.annotation.Config;

@RunWith(JUnit4.class)
public class RobolectricEnvironmentTest {
  private static RobolectricSession session;
  private static RobolectricEnvironment environment;

  @BeforeClass
  public static void openEnvironment() {
    session = RobolectricSession.builder().properties(testProperties()).build();
    environment = session.open(new Config.Builder().setSdk(34).build());
  }

  @AfterClass
  public static void closeEnvironment() {
    environment.close();
    session.close();
  }

  @Test
  public void run_executesOnAndroidMainThreadWithSandboxClassLoader() throws Exception {
    Thread testThread = Thread.currentThread();
    AtomicReference<Thread> mainThread = new AtomicReference<>();
    AtomicReference<ClassLoader> contextLoader = new AtomicReference<>();

    boolean onMainThread =
        environment.run(() -> {
          mainThread.set(Thread.currentThread());
          contextLoader.set(Thread.currentThread().getContextClassLoader());
          return AndroidProbe.read(environment, "isOnMainThread");
        });

    assertThat(mainThread.get()).isNotSameInstanceAs(testThread);
    assertThat(contextLoader.get()).isSameInstanceAs(environment.classLoader());
    assertThat(onMainThread).isTrue();
    assertThat(Thread.currentThread().getContextClassLoader())
        .isNotSameInstanceAs(environment.classLoader());
  }

  @Test
  public void run_rethrowsCheckedExceptionAsIs() {
    IOException thrown = new IOException("from action");

    IOException caught =
        assertThrows(
            IOException.class,
            () ->
                environment.run(() -> {
                  throw thrown;
                }));

    assertThat(caught).isSameInstanceAs(thrown);
  }

  @Test
  public void run_nestedRunsInPlace() throws Exception {
    Thread outer = environment.run(Thread::currentThread);
    Thread inner = environment.run(() -> environment.run(Thread::currentThread));

    assertThat(inner).isSameInstanceAs(outer);
  }

  @Test
  public void mainThreadExecutor_runsAsynchronouslyWithSandboxClassLoader() throws Exception {
    Thread mainThread = environment.run(Thread::currentThread);
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicReference<Thread> executionThread = new AtomicReference<>();
    AtomicReference<ClassLoader> contextLoader = new AtomicReference<>();

    CompletableFuture<Boolean> future =
        CompletableFuture.supplyAsync(
            () -> {
              executionThread.set(Thread.currentThread());
              contextLoader.set(Thread.currentThread().getContextClassLoader());
              started.countDown();
              try {
                release.await(5, SECONDS);
                return AndroidProbe.<Boolean>read(environment, "isOnMainThread");
              } catch (Exception e) {
                throw new AssertionError(e);
              }
            },
            environment.mainThreadExecutor());

    assertThat(started.await(5, SECONDS)).isTrue();
    assertThat(executionThread.get()).isSameInstanceAs(mainThread);
    assertThat(contextLoader.get()).isSameInstanceAs(environment.classLoader());
    release.countDown();
    assertThat(future.get(5, SECONDS)).isTrue();
  }

  @Test
  public void loadClass_returnsSandboxTwinAndPreservesSharedAndPrimitives() {
    Class<?> twin = environment.loadClass(AndroidProbe.class);

    assertThat(twin).isNotSameInstanceAs(AndroidProbe.class);
    assertThat(twin.getName()).isEqualTo(AndroidProbe.class.getName());
    assertThat(twin.getClassLoader()).isSameInstanceAs(environment.classLoader());
    assertThat(environment.loadClass(String.class)).isSameInstanceAs(String.class);
    assertThat(environment.loadClass(int.class)).isSameInstanceAs(int.class);
  }

  @Test
  public void reset_recreatesApplicationAndClearsStateInSameSandbox() throws Exception {
    try (RobolectricEnvironment dedicated = session.open(new Config.Builder().setSdk(34).build())) {
      ClassLoader loaderBefore = dedicated.classLoader();
      int appBefore = AndroidProbe.read(dedicated, "applicationIdentity");
      AndroidProbe.call(
          dedicated,
          "writePreference",
          new Class<?>[] {String.class, String.class},
          "greeting",
          "hello");
      assertThat(
              AndroidProbe.<String>callWithResult(
                  dedicated, "readPreference", new Class<?>[] {String.class}, "greeting"))
          .isEqualTo("hello");

      dedicated.reset();

      assertThat(dedicated.classLoader()).isSameInstanceAs(loaderBefore);
      assertThat(AndroidProbe.<Integer>read(dedicated, "applicationIdentity"))
          .isNotEqualTo(appBefore);
      assertThat(
              AndroidProbe.<String>callWithResult(
                  dedicated, "readPreference", new Class<?>[] {String.class}, "greeting"))
          .isNull();
    }
  }

  @Test
  public void diagnoseFailure_attachesUnexecutedMainLooperTasks() throws Exception {
    try (RobolectricEnvironment dedicated = session.open(new Config.Builder().setSdk(34).build())) {
      AndroidProbe.read(dedicated, "postToMainLooper");
      AssertionError failure = new AssertionError("boom");

      dedicated.diagnoseFailure(failure);

      assertThat(failure.getSuppressed()).isNotEmpty();
      AndroidProbe.read(dedicated, "idleMainLooper");
    }
  }

  @Test
  public void close_isIdempotentAndRejectsSubsequentCalls() {
    RobolectricEnvironment dedicated = session.open(new Config.Builder().setSdk(34).build());

    dedicated.close();
    dedicated.close();

    assertThrows(IllegalStateException.class, () -> dedicated.run(() -> 0));
    assertThrows(IllegalStateException.class, dedicated::reset);
    assertThrows(
        RejectedExecutionException.class, () -> dedicated.mainThreadExecutor().execute(() -> {}));
  }
}
