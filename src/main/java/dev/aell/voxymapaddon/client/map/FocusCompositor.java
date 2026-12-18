package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL41C;
import org.lwjgl.opengl.GL45C;

/**
 * Край области фокуса ({@link PlayerFocus}). Кадр с фокусом собирается так:
 * <ol>
 * <li>Voxy рисует мир без блоков, закрывающих цель (шейдер, режим {@link #MODE_HOLE}): только между камерой и целью — в
 * конусе от цели (~1.6 блока у неё) к камере, в круге {@link #HOLE} радиуса и выше пола под целью. За целью и под ней
 * ничего не убирается;</li>
 * <li>те же вызовы отрисовки ещё раз — в свой буфер и только с этими блоками (режим {@link #MODE_OCCLUDERS}): слой
 * «спереди»;</li>
 * <li>ещё внутри Voxy, до наложения его картинки на кадр игры ({@link #compositeVoxy}): в кольце от {@link #INNER} до края
 * выреза блоки «спереди» плавно возвращаются — дальше Voxy накладывает туман и прочее одинаково на всё, и цвета совпадают
 * с миром вокруг;</li>
 * <li>когда кадр игры готов (мир, существа, частицы — до интерфейса, {@link #composite}): кольцо размыто со слабой линзой.
 * Размытие растёт от внутреннего края и к внешнему сходит на нет без излома — контура нет. Существа в кольце размываются
 * вместе с миром.</li>
 * </ol>
 * Внутри — только сырой GL (как и сам Voxy): состояние, которое меняется, сохраняется и возвращается.
 */
public final class FocusCompositor {
   public static final int MODE_OFF = 0;
   public static final int MODE_HOLE = 1;
   public static final int MODE_OCCLUDERS = 2;
   /** Внутренний край кольца — доля радиуса: ближе к цели всё резко, блоков спереди нет. */
   private static final float INNER = 0.30F;
   /** Край выреза — доля радиуса: дальше блоки на месте, только размыты. */
   private static final float HOLE = 0.78F;
   /**
    * Самый широкий «колодец» в мире, блоков: при отдалении круг в точках экрана накрывал сотни блоков, и сквозь вырез было
    * видно небо. Дальше круг на экране сжимается, а совсем мелкий фокус выключается.
    */
   private static final float MAX_WELL = 20.0F;
   private static final float MIN_RADIUS_PX = 12.0F;
   /** Приближение (блоков на точку интерфейса), ближе которого круг держит размер в блоках мира. */
   private static final float REF_BPP = 0.05F;
   /** На сколько блоков вырез шире за каждый блок ближе к камере (см. шейдер). */
   private static final float CONE_SLOPE = 0.9F;

   private static final String VERTEX = """
      #version 450 core
      void main() {
          vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
          gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
      }
      """;
   /** Копия текстуры как есть. */
   private static final String COPY = """
      #version 450 core
      layout(binding = 0) uniform sampler2D uSource;
      out vec4 outColour;
      void main() {
          outColour = texelFetch(uSource, ivec2(gl_FragCoord.xy), 0);
      }
      """;
   /**
    * Возврат блоков «спереди» в картинку Voxy. В альфе слоя Voxy держит своё (не «есть ли блок»), поэтому покрытие —
    * заново: где блок нарисован — 1, где пусто — 0. Картинка Voxy — с прозрачностью (её Voxy накладывает по альфе).
    */
   private static final String VOXY_MIX = """
      #version 450 core
      layout(binding = 0) uniform sampler2D uBehind;
      layout(binding = 1) uniform sampler2D uFront;
      layout(location = 0) uniform vec2 uCenter;
      layout(location = 1) uniform vec3 uRadius;
      layout(location = 10) uniform int uFill;
      out vec4 outColour;

      bool drawn(vec4 c) {
          return c.a > 0.0 || c.r + c.g + c.b > 0.0;
      }

      float luma(vec3 c) {
          return dot(c, vec3(0.299, 0.587, 0.114));
      }

      void main() {
          float r = length(gl_FragCoord.xy - uCenter);
          if (r >= uRadius.y) {
              discard;
          }
          ivec2 p = ivec2(gl_FragCoord.xy);
          vec4 b = texelFetch(uBehind, p, 0);
          vec4 f = texelFetch(uFront, p, 0);
          float cover = drawn(f) ? 1.0 : 0.0;
          // дыра: на месте убранного блока за ним пусто или почти чёрно и много темнее самого блока — у блока под
          // убранным нет верхней грани (Voxy не строит граней между соседними блоками), видны тёмные недра. Место
          // закрашивается цветом убранного блока, темнее — как срез на разрезе
          if (uFill != 0 && cover > 0.0) {
              float lb = b.a < 0.01 ? 0.0 : luma(b.rgb);
              float lf = luma(f.rgb);
              float hole = (1.0 - smoothstep(0.035, 0.075, lb)) * smoothstep(0.15, 0.4, lf - lb * 3.0 + 0.1);
              b = vec4(mix(b.a < 0.01 ? f.rgb * 0.62 : b.rgb, f.rgb * 0.62, hole), max(b.a, hole));
          }
          float a = cover * smoothstep(uRadius.x, uRadius.y, r);
          float alpha = b.a * (1.0 - a) + a;
          vec3 rgb = b.rgb * b.a * (1.0 - a) + f.rgb * a;
          outColour = vec4(rgb / max(alpha, 1.0e-4), alpha);
      }
      """;
   /** Копия готового кадра игры (непрозрачная). */
   private static final String CAPTURE = """
      #version 450 core
      layout(binding = 0) uniform sampler2D uSource;
      out vec4 outColour;
      void main() {
          outColour = vec4(texelFetch(uSource, ivec2(gl_FragCoord.xy), 0).rgb, 1.0);
      }
      """;
   private static final String BLUR = """
      #version 450 core
      layout(binding = 0) uniform sampler2D uFrame;
      layout(location = 0) uniform vec2 uCenter;
      layout(location = 1) uniform vec3 uRadius;
      layout(location = 2) uniform vec2 uSize;
      layout(location = 4) uniform float uBlur;
      layout(location = 5) uniform float uFish;
      out vec4 outColour;

      // размытие радиусом sigma точек: уровень мип-цепочки + кольцо из 8 выборок (без квадратов от мипов)
      vec4 soft(vec2 uv, float sigma) {
          if (sigma < 0.6) {
              return textureLod(uFrame, uv, 0.0);
          }
          float lod = max(0.0, log2(sigma) - 0.7);
          vec2 px = sigma / uSize;
          vec4 acc = textureLod(uFrame, uv, lod) * 0.2;
          for (int i = 0; i < 8; i++) {
              float a = 0.7853982 * float(i) + 0.3926991;
              acc += textureLod(uFrame, uv + vec2(cos(a), sin(a)) * px, lod) * 0.1;
          }
          return acc;
      }

      void main() {
          vec2 d = gl_FragCoord.xy - uCenter;
          float r = length(d);
          if (r >= uRadius.z) {
              discard;
          }
          // растёт от внутреннего края до края выреза, к внешнему краю сходит на нет; у обоих краёв — без излома
          float glass = smoothstep(uRadius.x, uRadius.y, r) * (1.0 - smoothstep(uRadius.y, uRadius.z, r));
          // «рыбий глаз» вблизи: середина линзы показывает шире (выборка дальше от центра), к краю — без сдвига, стык
          // с миром ровный; соответствие r -> r·(1 + f·(1 − r/R)) монотонно при f < 1 — картинка не перехлёстывается
          float bend = uFish * (1.0 - r / uRadius.z);
          // слабая линза: картинка в кольце чуть стянута к центру
          float lens = 1.0 - 0.015 * glass;
          float sigma = uBlur * glass;
          vec2 uv = (uCenter + d * (1.0 + bend) * lens) / uSize;
          vec3 c = soft(uv, sigma).rgb;
          // едва заметная хроматическая аберрация «рыбьего глаза» (растёт с приближением вместе с ним): красный чуть наружу, синий чуть внутрь; в центре её нет, к
          // краям круга плавно растёт, а в узком пояске у самой границы мягко сходит на нет — без цветного шва с миром
          if (uFish > 0.001) {
              float t = r / uRadius.z;
              float spread = uFish * 0.012 * t * t * (1.0 - smoothstep(0.9, 1.0, t));
              c.r = soft((uCenter + d * ((1.0 + bend) * lens + spread)) / uSize, sigma).r;
              c.b = soft((uCenter + d * ((1.0 + bend) * lens - spread)) / uSize, sigma).b;
          }
          outColour = vec4(c, 1.0);
      }
      """;

   private static boolean broken;
   private static long composites;
   private static int copyProgram;
   private static int mixProgram;
   private static int captureProgram;
   private static int blurProgram;
   private static int vao;
   private static int width;
   private static int height;
   private static int frameTex;
   private static int voxyCopyTex;
   private static int frontTex;
   private static int frontDepth;
   private static int frontFbo;
   private static int frameFbo;
   private static int voxyCopyFbo;
   private static int outFbo;

   // кадр
   private static boolean frame;
   private static boolean stencilCopied;
   private static float centerX;
   private static float centerY;
   private static float radius;
   private static float well;
   private static float[] target = new float[3];
   private static float[] camera = new float[3];
   private static float[] forward = new float[3];
   private static float depth;
   private static float cut;
   private static float inner = INNER;
   private static float hole = HOLE;
   private static float coneBase = 1.6F;
   /** Сила «рыбьего глаза» (0 — нет): растёт при приближении. */
   private static float fish;

   private FocusCompositor() {
   }

   /**
    * Начало кадра Voxy (до отрисовки мира): считает круг на экране по матрицам кадра и очищает слой «спереди».
    * false — фокуса в этом кадре нет.
    */
   public static boolean begin(
      Matrix4f projection, Matrix4f modelView, double camX, double camY, double camZ, int w, int h, float clearDepth, boolean zeroToOne
   ) {
      frame = false;
      stencilCopied = false;
      if (broken || !PlayerFocus.active() || w <= 0 || h <= 0) {
         return false;
      }

      double tx = PlayerFocus.x();
      double ty = PlayerFocus.y();
      double tz = PlayerFocus.z();
      Vector4f clip = new Vector4f((float)(tx - camX), (float)(ty - camY), (float)(tz - camZ), 1.0F);
      new Matrix4f(projection).mul(modelView).transform(clip);
      if (clip.w <= 0.01F) {
         return false;
      }

      centerX = (clip.x / clip.w * 0.5F + 0.5F) * w;
      centerY = (clip.y / clip.w * 0.5F + 0.5F) * h;
      radius = (float)(PlayerFocus.sizeGuiPixels() * Minecraft.getInstance().getWindow().getGuiScale());
      // взгляд камеры в мире: третья строка поворота вида со знаком минус
      forward[0] = -modelView.m02();
      forward[1] = -modelView.m12();
      forward[2] = -modelView.m22();
      target[0] = (float)tx;
      target[1] = (float)ty;
      target[2] = (float)tz;
      camera[0] = (float)camX;
      camera[1] = (float)camY;
      camera[2] = (float)camZ;
      float along = (float)((tx - camX) * forward[0] + (ty - camY) * forward[1] + (tz - camZ) * forward[2]);
      // блоки на клетку перед целью и ближе — «спереди»
      depth = along - 1.0F;
      cut = PlayerFocus.cutY();
      // «колодец»: вертикальный цилиндр вокруг цели, на полу он виден как круг выреза (сплюснутый наклоном камеры)
      float blocksPerPixel = 2.0F * Math.max(along, 0.1F) / (Math.abs(projection.m11()) * h);
      // приближение (0 — обычное удаление, 1 — вплотную): линза шире и показывает больше вокруг цели
      float close = (float)Math.max(0.0, Math.min(1.0, Math.log(0.08 / Math.max(blocksPerPixel * Minecraft.getInstance().getWindow().getGuiScale(), 1.0E-4)) / Math.log(8.0)));
      // при приближении (мельче REF_BPP блоков на точку интерфейса) круг растёт вместе с картинкой: вокруг цели остаётся
      // та же область мира, что на обычном приближении
      float guiBpp = blocksPerPixel * (float)Minecraft.getInstance().getWindow().getGuiScale();
      radius *= Math.max(1.0F, REF_BPP / Math.max(guiBpp, 1.0E-4F));
      // не больше, чем помещается на экране: иначе круг обрезался краями кадра в прямоугольник
      radius = Math.min(radius, 0.5F * Math.min(w, h));
      fish = 0.35F * close;
      // вблизи кольцо размытия тоньше, а чистая середина и вырез шире: вокруг цели больше места без ущерба краю
      inner = INNER + (0.55F - INNER) * close;
      hole = HOLE + (0.88F - HOLE) * close;
      coneBase = 1.6F + 2.4F * close;
      float down = Math.max(0.25F, -forward[1]);
      radius = Math.min(radius, MAX_WELL * down / (hole * blocksPerPixel));
      if (radius < MIN_RADIUS_PX) {
         well = 0.0F;
         return false;
      }

      well = radius * hole * blocksPerPixel / down;
      try {
         ensureTargets(w, h);
         dev.aell.voxymapaddon.client.compat.Gx.glClearNamedFramebufferfv(frontFbo, GL11C.GL_COLOR, 0, new float[]{0.0F, 0.0F, 0.0F, 0.0F});
         dev.aell.voxymapaddon.client.compat.Gx.glClearNamedFramebufferfi(frontFbo, GL30C.GL_DEPTH_STENCIL, 0, clearDepth, 0);
      } catch (RuntimeException e) {
         fail(e);
         return false;
      }

      frame = true;
      return true;
   }

   /** Ширина выреза у самой цели, блоков (последний кадр; вблизи шире). */
   public static float coneBase() {
      return coneBase;
   }

   /** На сколько блоков вырез шире за блок ближе к камере. */
   public static float coneSlope() {
      return CONE_SLOPE;
   }

   /** Радиус «колодца» выреза в блоках (последний кадр). */
   public static float wellRadius() {
      return well;
   }

   /** В этом кадре фокуса нет (другой конвейер Voxy). */
   public static void cancel() {
      frame = false;
   }

   /** Сколько кадров собран край (для самотеста). */
   public static long composites() {
      return composites;
   }

   /** Фокус действует в текущем кадре Voxy. */
   public static boolean inFrame() {
      return frame;
   }

   /** Параметры выреза для шейдера Voxy (режим ставит вызывающий). */
   public static void upload(int program, int centerLoc, int radiusLoc, int targetLoc, int cameraLoc, int forwardLoc, int depthLoc, int wellLoc, int cutLoc) {
      if (cutLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(program, cutLoc, cut);
      }

      if (centerLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform2f(program, centerLoc, centerX, centerY);
      }

      if (radiusLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(program, radiusLoc, radius * hole);
      }

      if (targetLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform3f(program, targetLoc, target[0], target[1], target[2]);
      }

      if (cameraLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform3f(program, cameraLoc, camera[0], camera[1], camera[2]);
      }

      if (forwardLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform3f(program, forwardLoc, forward[0], forward[1], forward[2]);
      }

      if (depthLoc >= 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform1f(program, depthLoc, depth);
      }

      if (wellLoc >= 0) {
         // конус «камера → цель»: у самой цели вырез coneBase блоков (вблизи шире), к камере шире (за целью и под ней — ничего)
         dev.aell.voxymapaddon.client.compat.Gx.glProgramUniform2f(program, wellLoc, CONE_SLOPE, coneBase);
      }
   }

   /**
    * Второй вызов той же отрисовки — в слой «спереди». Вызывается сразу после основного вызова Voxy, всё нужное для
    * отрисовки уже привязано; меняется только буфер кадра (трафарет Voxy копируется в свой буфер раз за кадр).
    */
   public static void drawFront(Runnable draw) {
      int previous = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
      if (!stencilCopied) {
         // трафарет Voxy (где уже есть геометрия игры, Voxy не рисует) — в свой буфер: слой «спереди» подчиняется ему же
         stencilCopied = true;
         boolean scissor = dev.aell.voxymapaddon.client.compat.Gx.glIsEnabled(GL11C.GL_SCISSOR_TEST);
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(GL11C.GL_SCISSOR_TEST);
         dev.aell.voxymapaddon.client.compat.Gx.glBlitNamedFramebuffer(previous, frontFbo, 0, 0, width, height, 0, 0, width, height, GL11C.GL_STENCIL_BUFFER_BIT, GL11C.GL_NEAREST);
         toggle(GL11C.GL_SCISSOR_TEST, scissor);
      }

      dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, frontFbo);
      try {
         draw.run();
      } finally {
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, previous);
      }
   }

   /** Перед наложением картинки Voxy на кадр игры: блоки «спереди» возвращаются в кольце (в итоговой текстуре Voxy). */
   public static void compositeVoxy(int voxyColourTex) {
      if (!frame) {
         return;
      }

      withState(() -> {
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, voxyCopyFbo);
         dev.aell.voxymapaddon.client.compat.Gx.glUseProgram(copyProgram);
         dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(0, voxyColourTex);
         dev.aell.voxymapaddon.client.compat.Gx.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
         dev.aell.voxymapaddon.client.compat.Gx.glNamedFramebufferTexture(outFbo, GL30C.GL_COLOR_ATTACHMENT0, voxyColourTex, 0);
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, outFbo);
         dev.aell.voxymapaddon.client.compat.Gx.glUseProgram(mixProgram);
         dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(0, voxyCopyTex);
         dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(1, frontTex);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform2f(0, centerX, centerY);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform3f(1, radius * inner, radius * hole, radius);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform1i(10, System.getProperty("voxymap.noGapFill") == null ? 1 : 0);
         dev.aell.voxymapaddon.client.compat.Gx.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
      });
   }

   /** Кадр игры готов (до интерфейса): кольцо размыто со слабой линзой — в основном буфере кадра. */
   public static void composite(int colourTex, int w, int h) {
      if (!frame) {
         return;
      }

      frame = false;
      if (w != width || h != height) {
         // размер окна сменился посреди кадра — пропускаем кадр
         return;
      }

      composites++;
      // The blurred lens ring around the focus read as a smear on the map, so it is off unless asked for with
      // -Dvoxymap.focusBlur=true. The cut-away itself (the Voxy mix pass) stays.
      if (!Boolean.getBoolean("voxymap.focusBlur")) {
         return;
      }

      withState(() -> {
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, frameFbo);
         dev.aell.voxymapaddon.client.compat.Gx.glUseProgram(captureProgram);
         dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(0, colourTex);
         dev.aell.voxymapaddon.client.compat.Gx.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
         dev.aell.voxymapaddon.client.compat.Gx.glGenerateTextureMipmap(frameTex);
         dev.aell.voxymapaddon.client.compat.Gx.glNamedFramebufferTexture(outFbo, GL30C.GL_COLOR_ATTACHMENT0, colourTex, 0);
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, outFbo);
         // альфу кадра не трогаем
         dev.aell.voxymapaddon.client.compat.Gx.glColorMask(true, true, true, false);
         dev.aell.voxymapaddon.client.compat.Gx.glUseProgram(blurProgram);
         dev.aell.voxymapaddon.client.compat.Gx.glBindTextureUnit(0, frameTex);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform2f(0, centerX, centerY);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform3f(1, radius * inner, radius * hole, radius);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform2f(2, width, height);
         dev.aell.voxymapaddon.client.compat.Gx.glUniform1f(4, Math.max(1.5F, Math.min(7.0F, radius * 0.03F)));
         dev.aell.voxymapaddon.client.compat.Gx.glUniform1f(5, fish);
         dev.aell.voxymapaddon.client.compat.Gx.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
      });
   }

   /** Полноэкранные проходы с сохранением и возвратом всего состояния GL, которое они меняют. */
   private static void withState(Runnable passes) {
      int prevProgram = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
      int prevVao = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
      int prevDraw = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
      int prevRead = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
      int[] viewport = new int[4];
      dev.aell.voxymapaddon.client.compat.Gx.glGetIntegerv(GL11C.GL_VIEWPORT, viewport);
      boolean blend = dev.aell.voxymapaddon.client.compat.Gx.glIsEnabled(GL11C.GL_BLEND);
      boolean depthTest = dev.aell.voxymapaddon.client.compat.Gx.glIsEnabled(GL11C.GL_DEPTH_TEST);
      boolean stencil = dev.aell.voxymapaddon.client.compat.Gx.glIsEnabled(GL11C.GL_STENCIL_TEST);
      boolean cull = dev.aell.voxymapaddon.client.compat.Gx.glIsEnabled(GL11C.GL_CULL_FACE);
      boolean scissor = dev.aell.voxymapaddon.client.compat.Gx.glIsEnabled(GL11C.GL_SCISSOR_TEST);
      int prevActive = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
      int[] prevTex = new int[3];
      int[] prevSampler = new int[3];
      for (int unit = 0; unit < 3; unit++) {
         dev.aell.voxymapaddon.client.compat.Gx.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
         prevTex[unit] = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
         prevSampler[unit] = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(GL33C.GL_SAMPLER_BINDING);
      }

      byte[] maskBytes = new byte[]{1, 1, 1, 1};
      try (org.lwjgl.system.MemoryStack stack = org.lwjgl.system.MemoryStack.stackPush()) {
         java.nio.ByteBuffer buf = stack.malloc(4);
         dev.aell.voxymapaddon.client.compat.Gx.glGetBooleanv(GL11C.GL_COLOR_WRITEMASK, buf);
         buf.get(maskBytes);
      }

      try {
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(GL11C.GL_BLEND);
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(GL11C.GL_DEPTH_TEST);
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(GL11C.GL_STENCIL_TEST);
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(GL11C.GL_CULL_FACE);
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(GL11C.GL_SCISSOR_TEST);
         dev.aell.voxymapaddon.client.compat.Gx.glColorMask(true, true, true, true);
         dev.aell.voxymapaddon.client.compat.Gx.glViewport(0, 0, width, height);
         dev.aell.voxymapaddon.client.compat.Gx.glBindVertexArray(vao);
         dev.aell.voxymapaddon.client.compat.Gx.glBindSampler(0, 0);
         dev.aell.voxymapaddon.client.compat.Gx.glBindSampler(1, 0);
         passes.run();
      } catch (RuntimeException e) {
         fail(e);
      } finally {
         dev.aell.voxymapaddon.client.compat.Gx.glUseProgram(prevProgram);
         dev.aell.voxymapaddon.client.compat.Gx.glBindVertexArray(prevVao);
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, prevDraw);
         dev.aell.voxymapaddon.client.compat.Gx.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, prevRead);
         dev.aell.voxymapaddon.client.compat.Gx.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
         for (int unit = 0; unit < 3; unit++) {
            dev.aell.voxymapaddon.client.compat.Gx.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
            dev.aell.voxymapaddon.client.compat.Gx.glBindTexture(GL11C.GL_TEXTURE_2D, prevTex[unit]);
            dev.aell.voxymapaddon.client.compat.Gx.glBindSampler(unit, prevSampler[unit]);
         }

         dev.aell.voxymapaddon.client.compat.Gx.glActiveTexture(prevActive);
         dev.aell.voxymapaddon.client.compat.Gx.glColorMask(maskBytes[0] != 0, maskBytes[1] != 0, maskBytes[2] != 0, maskBytes[3] != 0);
         toggle(GL11C.GL_BLEND, blend);
         toggle(GL11C.GL_DEPTH_TEST, depthTest);
         toggle(GL11C.GL_STENCIL_TEST, stencil);
         toggle(GL11C.GL_CULL_FACE, cull);
         toggle(GL11C.GL_SCISSOR_TEST, scissor);
      }
   }

   private static void toggle(int cap, boolean on) {
      if (on) {
         dev.aell.voxymapaddon.client.compat.Gx.glEnable(cap);
      } else {
         dev.aell.voxymapaddon.client.compat.Gx.glDisable(cap);
      }
   }

   private static void ensureTargets(int w, int h) {
      if (copyProgram == 0) {
         copyProgram = program(COPY);
         mixProgram = program(VOXY_MIX);
         captureProgram = program(CAPTURE);
         blurProgram = program(BLUR);
         vao = dev.aell.voxymapaddon.client.compat.Gx.glCreateVertexArrays();
         frontFbo = dev.aell.voxymapaddon.client.compat.Gx.glCreateFramebuffers();
         frameFbo = dev.aell.voxymapaddon.client.compat.Gx.glCreateFramebuffers();
         voxyCopyFbo = dev.aell.voxymapaddon.client.compat.Gx.glCreateFramebuffers();
         outFbo = dev.aell.voxymapaddon.client.compat.Gx.glCreateFramebuffers();
      }

      if (w == width && h == height && frameTex != 0) {
         return;
      }

      if (frameTex != 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glDeleteTextures(frameTex);
         dev.aell.voxymapaddon.client.compat.Gx.glDeleteTextures(voxyCopyTex);
         dev.aell.voxymapaddon.client.compat.Gx.glDeleteTextures(frontTex);
         dev.aell.voxymapaddon.client.compat.Gx.glDeleteRenderbuffers(frontDepth);
      }

      width = w;
      height = h;
      frameTex = texture(w, h, 32 - Integer.numberOfLeadingZeros(Math.max(w, h)));
      voxyCopyTex = texture(w, h, 1);
      frontTex = texture(w, h, 1);
      frontDepth = dev.aell.voxymapaddon.client.compat.Gx.glCreateRenderbuffers();
      dev.aell.voxymapaddon.client.compat.Gx.glNamedRenderbufferStorage(frontDepth, GL30C.GL_DEPTH24_STENCIL8, w, h);
      dev.aell.voxymapaddon.client.compat.Gx.glNamedFramebufferTexture(frontFbo, GL30C.GL_COLOR_ATTACHMENT0, frontTex, 0);
      dev.aell.voxymapaddon.client.compat.Gx.glNamedFramebufferRenderbuffer(frontFbo, GL30C.GL_DEPTH_STENCIL_ATTACHMENT, GL30C.GL_RENDERBUFFER, frontDepth);
      dev.aell.voxymapaddon.client.compat.Gx.glNamedFramebufferTexture(frameFbo, GL30C.GL_COLOR_ATTACHMENT0, frameTex, 0);
      dev.aell.voxymapaddon.client.compat.Gx.glNamedFramebufferTexture(voxyCopyFbo, GL30C.GL_COLOR_ATTACHMENT0, voxyCopyTex, 0);
      int status = dev.aell.voxymapaddon.client.compat.Gx.glCheckNamedFramebufferStatus(frontFbo, GL30C.GL_FRAMEBUFFER);
      if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) {
         throw new IllegalStateException("focus framebuffer incomplete: " + status);
      }
   }

   private static int texture(int w, int h, int levels) {
      int tex = dev.aell.voxymapaddon.client.compat.Gx.glCreateTextures(GL11C.GL_TEXTURE_2D);
      dev.aell.voxymapaddon.client.compat.Gx.glTextureStorage2D(tex, levels, GL11C.GL_RGBA8, w, h);
      dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(tex, GL11C.GL_TEXTURE_MIN_FILTER, levels > 1 ? GL11C.GL_LINEAR_MIPMAP_LINEAR : GL11C.GL_LINEAR);
      dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(tex, GL11C.GL_TEXTURE_MAG_FILTER, GL11C.GL_LINEAR);
      dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(tex, GL11C.GL_TEXTURE_WRAP_S, GL13C.GL_CLAMP_TO_EDGE);
      dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(tex, GL11C.GL_TEXTURE_WRAP_T, GL13C.GL_CLAMP_TO_EDGE);
      return tex;
   }

   private static int program(String fragment) {
      int vs = shader(GL20C.GL_VERTEX_SHADER, VERTEX);
      int fs = shader(GL20C.GL_FRAGMENT_SHADER, fragment);
      int p = dev.aell.voxymapaddon.client.compat.Gx.glCreateProgram();
      dev.aell.voxymapaddon.client.compat.Gx.glAttachShader(p, vs);
      dev.aell.voxymapaddon.client.compat.Gx.glAttachShader(p, fs);
      dev.aell.voxymapaddon.client.compat.Gx.glLinkProgram(p);
      dev.aell.voxymapaddon.client.compat.Gx.glDeleteShader(vs);
      dev.aell.voxymapaddon.client.compat.Gx.glDeleteShader(fs);
      if (dev.aell.voxymapaddon.client.compat.Gx.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
         throw new IllegalStateException("focus shader link: " + dev.aell.voxymapaddon.client.compat.Gx.glGetProgramInfoLog(p));
      }

      return p;
   }

   private static int shader(int type, String source) {
      int s = dev.aell.voxymapaddon.client.compat.Gx.glCreateShader(type);
      dev.aell.voxymapaddon.client.compat.Gx.glShaderSource(s, source);
      dev.aell.voxymapaddon.client.compat.Gx.glCompileShader(s);
      if (dev.aell.voxymapaddon.client.compat.Gx.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
         throw new IllegalStateException("focus shader compile: " + dev.aell.voxymapaddon.client.compat.Gx.glGetShaderInfoLog(s));
      }

      return s;
   }

   private static void fail(RuntimeException e) {
      broken = true;
      frame = false;
      VoxyMapClient.LOGGER.warn("[VoxyMap] Focus edge effect is off: {}", e.getMessage());
   }
}
