package org.robolectric.runner.common;

import static com.google.common.truth.Truth.assertThat;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertThrows;
import static org.robolectric.runner.common.TestProperties.testProperties;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.view.View;
import android.view.View.MeasureSpec;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/**
 * Exercises {@link RobolectricSession} the way a REPL or preview renderer uses it: open an Android
 * environment once, dynamically load each snippet in a child class loader whose parent is {@link
 * RobolectricEnvironment#classLoader()}, and evaluate snippets against shared Android state.
 */
@RunWith(JUnit4.class)
public class ReplTest {
  private static final String PREFERENCES = "repl";
  private static final String GREETING = "greeting";
  private static final int SIZE = 16;

  @Test
  public void linesOfARepl_useAndroidAndShareState() throws Exception {
    withRepl(android -> {
      evaluate(android, RememberGreeting.class);

      assertThat(evaluate(android, RecallGreeting.class)).isEqualTo("hello");
    });
  }

  @Test
  public void lineOfARepl_rendersViewWithNativeGraphics() throws Exception {
    withRepl(android -> {
      int[] pixels = (int[]) evaluate(android, RenderRedOval.class);

      // Native graphics renders the red oval inside the center while leaving corners clear.
      assertThat(pixels).asList().containsExactly(Color.RED, Color.TRANSPARENT).inOrder();
    });
  }

  @Test
  public void reset_clearsReplStateWhileKeepingSandboxClassLoader() throws Exception {
    withRepl(android -> {
      ClassLoader loaderBefore = android.classLoader();
      evaluate(android, RememberGreeting.class);
      assertThat(evaluate(android, RecallGreeting.class)).isEqualTo("hello");

      android.reset();

      assertThat(android.classLoader()).isSameInstanceAs(loaderBefore);
      assertThat(evaluate(android, RecallGreeting.class)).isNull();
    });
  }

  @Test
  public void failingLine_doesNotBreakSubsequentReplEvaluations() throws Exception {
    withRepl(android -> {
      IllegalStateException caught =
          assertThrows(IllegalStateException.class, () -> evaluate(android, FailingLine.class));
      assertThat(caught).hasMessageThat().isEqualTo("repl failure");

      evaluate(android, RememberGreeting.class);
      assertThat(evaluate(android, RecallGreeting.class)).isEqualTo("hello");
    });
  }

  @Test
  public void asyncLine_evaluatesThroughMainThreadExecutor() throws Exception {
    withRepl(android -> {
      LineClassLoader loader = new LineClassLoader(android.classLoader(), RememberGreeting.class);
      CompletableFuture<Object> write =
          CompletableFuture.supplyAsync(
              () -> invokeLine(loader, RememberGreeting.class), android.mainThreadExecutor());
      assertThat(write.get(5, SECONDS)).isEqualTo(true);

      assertThat(evaluate(android, RecallGreeting.class)).isEqualTo("hello");
    });
  }

  @FunctionalInterface
  private interface ReplAction {
    void accept(RobolectricEnvironment android) throws Exception;
  }

  private static void withRepl(ReplAction action) throws Exception {
    try (RobolectricSession session =
            RobolectricSession.builder().properties(testProperties()).build();
        RobolectricEnvironment android =
            session.open(new Config.Builder().setSdk(34).build(), GraphicsMode.Mode.NATIVE)) {
      action.accept(android);
    }
  }

  private static Object evaluate(RobolectricEnvironment android, Class<? extends Callable<?>> line)
      throws Exception {
    LineClassLoader loader = new LineClassLoader(android.classLoader(), line);
    return android.run(() ->
        ((Callable<?>) loader.loadClass(line.getName()).getDeclaredConstructor().newInstance())
            .call());
  }

  private static Object invokeLine(LineClassLoader loader, Class<? extends Callable<?>> line) {
    try {
      return ((Callable<?>) loader.loadClass(line.getName()).getDeclaredConstructor().newInstance())
          .call();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  /** Loads one REPL snippet itself and delegates Android/library classes to the sandbox loader. */
  private static final class LineClassLoader extends ClassLoader {
    private final Class<?> line;

    LineClassLoader(ClassLoader parent, Class<?> line) {
      super(parent);
      this.line = line;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      if (name.equals(line.getName())) {
        synchronized (getClassLoadingLock(name)) {
          Class<?> loaded = findLoadedClass(name);
          if (loaded == null) {
            loaded = defineLine(name);
          }
          if (resolve) {
            resolveClass(loaded);
          }
          return loaded;
        }
      }
      return super.loadClass(name, resolve);
    }

    private Class<?> defineLine(String name) throws ClassNotFoundException {
      String resource = "/" + name.replace('.', '/') + ".class";
      try (InputStream stream = line.getResourceAsStream(resource)) {
        if (stream == null) {
          throw new ClassNotFoundException(name);
        }
        byte[] bytes = stream.readAllBytes();
        return defineClass(name, bytes, 0, bytes.length);
      } catch (IOException e) {
        throw new ClassNotFoundException(name, e);
      }
    }
  }

  /** A REPL line that mutates Android state. */
  public static final class RememberGreeting implements Callable<Boolean> {
    @Override
    public Boolean call() {
      return RuntimeEnvironment.getApplication()
          .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
          .edit()
          .putString(GREETING, "hello")
          .commit();
    }
  }

  /** A REPL line that reads state written by an earlier line. */
  public static final class RecallGreeting implements Callable<String> {
    @Override
    public String call() {
      return RuntimeEnvironment.getApplication()
          .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
          .getString(GREETING, null);
    }
  }

  /** A REPL line that throws an exception. */
  public static final class FailingLine implements Callable<Void> {
    @Override
    public Void call() {
      throw new IllegalStateException("repl failure");
    }
  }

  /** A REPL line that draws a red oval and returns center and corner pixel colors. */
  public static final class RenderRedOval implements Callable<int[]> {
    @Override
    public int[] call() {
      ShapeDrawable oval = new ShapeDrawable(new OvalShape());
      oval.getPaint().setColor(Color.RED);
      View view = new View(RuntimeEnvironment.getApplication());
      view.setBackground(oval);
      int side = MeasureSpec.makeMeasureSpec(SIZE, MeasureSpec.EXACTLY);
      view.measure(side, side);
      view.layout(0, 0, SIZE, SIZE);
      Bitmap bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888);
      view.draw(new Canvas(bitmap));
      return new int[] {bitmap.getPixel(SIZE / 2, SIZE / 2), bitmap.getPixel(0, 0)};
    }
  }
}
