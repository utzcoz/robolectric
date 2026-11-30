package org.robolectric.internal.bytecode;

import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertThrows;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class SandboxTest {
  private Sandbox sandbox;

  @Before
  public void setUp() {
    InstrumentationConfiguration config = InstrumentationConfiguration.newBuilder().build();
    sandbox = new Sandbox(new SandboxClassLoader(config));
  }

  @After
  public void tearDown() {
    if (!sandbox.isShutdown()) {
      sandbox.shutdown();
    }
  }

  @Test
  public void executeOnMainThread_runsAsynchronouslyOnSandboxMainThread() throws Exception {
    Thread mainThread = sandbox.runOnMainThread(Thread::currentThread);
    CountDownLatch started = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    CountDownLatch completed = new CountDownLatch(1);
    AtomicReference<Thread> executionThread = new AtomicReference<>();

    sandbox.executeOnMainThread(() -> {
      executionThread.set(Thread.currentThread());
      started.countDown();
      try {
        release.await(5, SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        completed.countDown();
      }
    });

    // executeOnMainThread returned immediately even while the task is waiting on release.
    assertThat(started.await(5, SECONDS)).isTrue();
    assertThat(executionThread.get()).isSameInstanceAs(mainThread);
    release.countDown();
    assertThat(completed.await(5, SECONDS)).isTrue();
  }

  @Test
  public void executeOnMainThread_afterShutdown_throwsRejectedExecutionException() {
    sandbox.shutdown();

    assertThrows(RejectedExecutionException.class, () -> sandbox.executeOnMainThread(() -> {}));
  }
}
