package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import dev.aell.voxymapaddon.client.compat.DynamicTexture;

/**
 * Отрисовка 2D-карты плитками {@link Map2dEngine}. Текстуры живут, пока жив мир (между открытиями карты), поэтому
 * повторное открытие мгновенное. В кадре — только загрузка готовых пикселей в текстуры (с ограничением на кадр)
 * и вывод; всё остальное считают рабочие потоки движка. Пока подробной плитки нет, под ней видна более грубая.
 */
public final class Map2dTiles {
   private static final int W = Map2dEngine.W;
   private static final int MAX_LEVEL = Map2dEngine.MAX_LEVEL;
   private static final int MAX_TILES = 4000;
   private static final int UPLOADS_PER_FRAME = 64;
   private static final long RETRY_NANOS = 1_500_000_000L;
   private static final long STALE_NANOS = 1_200_000_000L;
   private static final long LOST_NANOS = 15_000_000_000L;

   record Key(int lvl, int tx, int tz, int variant) {
   }

   private static final class Tile {
      DynamicTexture texture;
      /** Имя текстуры в игре — нужно, чтобы нарисовать плитку в мире (крышка среза в 3D). */
      net.minecraft.resources.Identifier id;
      int[] pixels;
      boolean requested;
      boolean stale;
      long requestedAt;
      long retryAt;
      long usedAt;
   }

   private final Map2dEngine engine;
   private final Map<Key, Tile> tiles = new HashMap<>();
   private final Set<Key> wanted = ConcurrentHashMap.newKeySet();
   private int uploadsLeft;
   private final int[] uploadBuffer = new int[W * W];
   private int drawnLast;
   private int totalLast;
   private int fallbackVariant = Map2dEngine.SURFACE;
   private int lastVariant = Map2dEngine.SURFACE;

   Map2dTiles(Map2dEngine engine) {
      this.engine = engine;
   }

   /** Держит ли отрисовщик эту плитку (иначе готовые пиксели рабочим потокам незачем отдавать). */
   boolean wants(int lvl, int tx, int tz, int variant) {
      return this.wanted.contains(new Key(lvl, tx, tz, variant));
   }

   public int drawnTiles() {
      return this.drawnLast;
   }

   /** Нарисованы ли в последнем кадре все плитки нужного уровня. */
   public boolean complete() {
      return this.totalLast > 0 && this.drawnLast == this.totalLast;
   }

   static int levelFor(double blocksPerPixel) {
      // уровень не грубее экрана (точка плитки не крупнее пикселя), остальное сглаживает фильтр
      int lvl = (int)Math.floor(Math.log(Math.max(0.25, blocksPerPixel)) / Math.log(2.0) + 1.0E-6);
      return Math.max(0, Math.min(MAX_LEVEL, lvl));
   }

   /** Разбор готовых плиток движка; вызывается и в тике, чтобы при закрытой карте очередь не копилась. */
   void drain() {
      long now = System.nanoTime();
      Map2dEngine.Ready r;
      while ((r = this.engine.poll()) != null) {
         Tile tile = this.tiles.get(new Key(r.lvl(), r.tx(), r.tz(), r.variant()));
         if (tile == null) {
            continue;
         }

         if (r.invalidate()) {
            tile.stale = true;
            continue;
         }

         tile.requested = false;
         if (r.pixels() == null) {
            tile.retryAt = now + RETRY_NANOS;
         } else {
            tile.pixels = r.pixels();
            tile.stale = false;
         }
      }
   }

   /**
    * Рисует плитки вокруг (centerX, centerZ); bpp — блоков на пиксель интерфейса, variant — поверхность или высота
    * среза слоёв ({@link Map2dEngine#SURFACE}).
    */
   public void draw(GuiGraphicsExtractor g, int width, int height, double centerX, double centerZ, double bpp, int variant) {
      this.engine.pump();
      this.engine.setWantedVariant(variant);
      this.drain();
      this.uploadsLeft = UPLOADS_PER_FRAME;
      if (variant != this.lastVariant) {
         // при смене среза старый срез виден, пока новый не готов, — без мигания пустотой
         this.fallbackVariant = this.lastVariant;
         this.lastVariant = variant;
      }

      int lvl = levelFor(bpp);
      // Вся карта сдвигается как одно целое: начало координат привязано к физическим пикселям экрана, плитки ставятся
      // дробными координатами через общий сдвиг/масштаб. Раньше каждая плитка округлялась до пикселя интерфейса сама
      // по себе (при масштабе интерфейса 2–3 — ступеньки по 2–3 пикселя), плитки на ходу растягивались — карта «плавала».
      double guiScale = Math.max(1, net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale());
      double ox = Math.round((width / 2.0 - centerX / bpp) * guiScale) / guiScale;
      double oz = Math.round((height / 2.0 - centerZ / bpp) * guiScale) / guiScale;
      View view = new View(width, height, ox, oz, bpp);
      if (this.fallbackVariant != variant) {
         this.drawLevel(g, view, lvl, this.fallbackVariant, false);
      }

      // под недогруженной плиткой — то, что уже есть: грубее, затем подробнее (при отдалении он ещё в памяти)
      int under = Math.min(MAX_LEVEL, lvl + 2);
      if (under != lvl) {
         // у среза слоёв подложку не заказываем: обзорная плитка тянет расчёт в 4–16 раз большей площади, чем видно;
         // вместо неё виден прошлый срез
         this.drawLevel(g, view, under, variant, variant == Map2dEngine.SURFACE);
      }

      if (lvl + 1 < under) {
         this.drawLevel(g, view, lvl + 1, variant, false);
      }

      if (lvl > 0) {
         this.drawLevel(g, view, lvl - 1, variant, false);
      }

      int[] counts = this.drawLevel(g, view, lvl, variant, true);
      this.drawnLast = counts[0];
      this.totalLast = counts[1];
      if (counts[0] == counts[1] && counts[1] > 0) {
         this.fallbackVariant = variant;
      }

      this.evict();
   }

   /** Экран: размер, где на экране мировая точка (0, 0) и блоков на пиксель интерфейса. */
   private record View(int width, int height, double ox, double oz, double bpp) {
   }

   /** Возвращает {нарисовано, всего плиток в кадре}. */
   private int[] drawLevel(GuiGraphicsExtractor g, View view, int lvl, int variant, boolean request) {
      int span = W << lvl;
      double bpp = view.bpp();
      double minX = -view.ox() * bpp;
      double maxX = (view.width() - view.ox()) * bpp;
      double minZ = -view.oz() * bpp;
      double maxZ = (view.height() - view.oz()) * bpp;
      double cx = (minX + maxX) / 2.0;
      double cz = (minZ + maxZ) / 2.0;
      int tx0 = (int)Math.floor(minX / span);
      int tx1 = (int)Math.floor(maxX / span);
      int tz0 = (int)Math.floor(minZ / span);
      int tz1 = (int)Math.floor(maxZ / span);
      List<Key> keys = new ArrayList<>();
      for (int tz = tz0; tz <= tz1; tz++) {
         for (int tx = tx0; tx <= tx1; tx++) {
            keys.add(new Key(lvl, tx, tz, variant));
         }
      }

      // ближние к центру плитки просим и загружаем первыми
      keys.sort((a, b) -> Double.compare(dist(a, span, cx, cz), dist(b, span, cx, cz)));
      float side = (float)(span / bpp);
      var sampler = RenderSystem.getSamplerCache().getClampToEdge(side / W >= 0.999F ? FilterMode.NEAREST : FilterMode.LINEAR);
      int drawn = 0;
      long now = System.nanoTime();
      for (Key key : keys) {
         Tile tile = this.touch(key, request, now, (MAX_LEVEL - lvl) * 1000.0 + Math.sqrt(dist(key, span, cx, cz)) / span);
         if (tile == null) {
            continue;
         }

         if (tile.texture != null) {
            float x0 = (float)(view.ox() + key.tx() * (double)span / bpp);
            float z0 = (float)(view.oz() + key.tz() * (double)span / bpp);
            float x1 = (float)(view.ox() + (key.tx() + 1) * (double)span / bpp);
            float z1 = (float)(view.oz() + (key.tz() + 1) * (double)span / bpp);
            // Микроперекрытие (+0.5px), устраняющее субпиксельные щели/полосы фона между соседними плитками
            float w = (x1 - x0) + 0.5F;
            float h = (z1 - z0) + 0.5F;
            g.pose().pushMatrix();
            g.pose().translate(x0, z0);
            g.pose().scale(w / W, h / W);
            g.blit(tile.texture.getTextureView(), sampler, 0, 0, W, W, 0.0F, 1.0F, 0.0F, 1.0F);
            g.pose().popMatrix();
            drawn++;
         }
      }

      return new int[]{drawn, keys.size()};
   }

   /** Плитка из памяти; при request — создать, заказать у движка, если нет или устарела. Готовые пиксели загружаются. */
   private Tile touch(Key key, boolean request, long now, double priority) {
      Tile tile = this.tiles.get(key);
      if (tile == null) {
         if (!request) {
            return null;
         }

         tile = new Tile();
         this.tiles.put(key, tile);
         this.wanted.add(key);
      }

      tile.usedAt = now;
      if (request) {
         boolean lost = tile.requested && now - tile.requestedAt > LOST_NANOS;
         boolean missing = tile.texture == null && tile.pixels == null && !tile.requested && now >= tile.retryAt;
         boolean refresh = tile.stale && !tile.requested && now - tile.requestedAt > STALE_NANOS;
         if (missing || refresh || lost) {
            tile.requested = true;
            tile.requestedAt = now;
            this.engine.request(key.lvl(), key.tx(), key.tz(), key.variant(), priority);
         }
      }

      if (tile.pixels != null && this.uploadsLeft > 0) {
         this.upload(tile);
      }

      return tile;
   }

   private static int capIds;
   private long capLogAt;

   /**
    * Крышка среза слоёв в 3D-карте: там, где на высоте среза стоит блок, — плоскость его цвета (как в 2D-срезе), с полным
    * светом неба: игра сама освещает её как солнце днём и луна ночью. Сквозь пустые места видно 3D ниже среза.
    * Без крышки срезанная порода просвечивала: у Voxy нет граней внутри сплошного камня.
    */
   public void drawCap3D(net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext context, int slice, double centerX, double centerZ, double bpp, double[] bounds) {
      int variant = Map2dEngine.capVariant(slice);
      this.engine.pump();
      this.engine.setWantedVariant(variant);
      this.drain();
      this.uploadsLeft = UPLOADS_PER_FRAME;
      var mc = net.minecraft.client.Minecraft.getInstance();
      net.minecraft.world.phys.Vec3 cam = mc.gameRenderer.mainCamera().position();
      long now = System.nanoTime();
      // Две зоны вместо дерева уровней: в центре — подробные плитки (точка ≈ пиксель), по краям — в 8 раз грубее;
      // обе заказываются сразу. Пока подробной нет, на её месте — кусок грубой (без наложения плоскостей друг на друга).
      double reach = Math.max(256.0, bpp * Math.max(mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()) * 0.6);
      int fine = levelFor(bpp);
      int coarse;
      int cx0;
      int cx1;
      int cz0;
      int cz1;
      while (true) {
         coarse = Math.min(MAX_LEVEL, fine + 3);
         int spanC = W << coarse;
         cx0 = (int)Math.floor((centerX - reach) / spanC);
         cx1 = (int)Math.floor((centerX + reach) / spanC);
         cz0 = (int)Math.floor((centerZ - reach) / spanC);
         cz1 = (int)Math.floor((centerZ + reach) / spanC);
         int per = 1 << (coarse - fine);
         if ((long)(cx1 - cx0 + 1) * (cz1 - cz0 + 1) * per * per <= 324L || fine >= MAX_LEVEL) {
            break;
         }

         fine++;
      }

      int spanC = W << coarse;
      int spanF = W << fine;
      int per = 1 << (coarse - fine);
      float y = (float)(slice + 1.0 - cam.y);
      // фокус под срезом (игрок в пещере): в крышке дыра там, где луч «камера → цель» проходит её плоскость
      double[] hole = focusHole(slice + 1.0);
      int submitted = 0;
      // центр: подробные плитки, ближние к центру — первыми
      List<Key> inner = new ArrayList<>();
      for (int tz = cz0 * per; tz < (cz1 + 1) * per; tz++) {
         for (int tx = cx0 * per; tx < (cx1 + 1) * per; tx++) {
            inner.add(new Key(fine, tx, tz, variant));
         }
      }

      inner.sort((ka, kb) -> Double.compare(dist(ka, spanF, centerX, centerZ), dist(kb, spanF, centerX, centerZ)));
      // вблизи (блок крупнее пикселя) крышка — из настоящих верхних граней блоков на срезе, с их текстурами
      int honestLeft = bpp <= 1.0 ? HONEST_TILES : 0;
      for (Key key : inner) {
         if (honestLeft > 0) {
            honestLeft--;
            float[] quads = this.honestQuads(key, slice, (MAX_LEVEL - fine) * 1000.0 - 100.0);
            if (quads != null && hole != null) {
               quads = withoutHole(quads, key.tx() * (double)spanF, key.tz() * (double)spanF, hole);
            }

            if (quads != null) {
               this.submitHonest(context, quads, key.tx() * (double)spanF - cam.x, y, key.tz() * (double)spanF - cam.z);
               submitted++;
               continue;
            }
         }

         Tile tile = this.touch(key, true, now, (MAX_LEVEL - fine) * 1000.0 + Math.sqrt(dist(key, spanF, centerX, centerZ)) / spanF);
         float u0 = 0.0F;
         float v0 = 0.0F;
         float uv = 1.0F;
         if (tile == null || tile.texture == null) {
            // пока подробной нет — соответствующий кусок грубой плитки
            Key parent = new Key(coarse, Math.floorDiv(key.tx(), per), Math.floorDiv(key.tz(), per), variant);
            tile = this.touch(parent, true, now, (MAX_LEVEL - coarse) * 1000.0);
            if (tile == null || tile.texture == null) {
               continue;
            }

            uv = 1.0F / per;
            u0 = Math.floorMod(key.tx(), per) * uv;
            v0 = Math.floorMod(key.tz(), per) * uv;
         }

         this.submitCapHoled(context, tile, key.tx() * (double)spanF, key.tz() * (double)spanF, cam, y, spanF, u0, v0, uv, hole);
         submitted++;
      }

      // края: грубые плитки на всю видимую область, кроме центра
      for (int tz = (int)Math.floor(bounds[1] / spanC); tz <= (int)Math.floor(bounds[3] / spanC); tz++) {
         for (int tx = (int)Math.floor(bounds[0] / spanC); tx <= (int)Math.floor(bounds[2] / spanC); tx++) {
            if (tx >= cx0 && tx <= cx1 && tz >= cz0 && tz <= cz1) {
               continue;
            }

            Key key = new Key(coarse, tx, tz, variant);
            Tile tile = this.touch(key, true, now, (MAX_LEVEL - coarse) * 1000.0 + 500.0 + Math.sqrt(dist(key, spanC, centerX, centerZ)) / spanC);
            if (tile != null && tile.texture != null) {
               this.submitCapHoled(context, tile, tx * (double)spanC, tz * (double)spanC, cam, y, spanC, 0.0F, 0.0F, 1.0F, hole);
               submitted++;
            }
         }
      }

      if (submitted > 0 && this.capLogAt == 0L) {
         // одна строка на сеанс — чтобы по логу игрока было видно, что крышка среза дошла до отрисовки
         this.capLogAt = now;
         dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.info("[VoxyMap] layer cap: slice {} fine {} coarse {} submitted {}", slice, fine, coarse, submitted);
      }

      this.evict();
   }

   /**
    * Дыра фокуса в крышке на высоте planeY: {x, z, радиус} в мире или null — фокуса нет, или цель выше крышки (тогда
    * её и так видно). Центр — где луч от цели к камере пересекает плоскость, радиус — ширина выреза на этом расстоянии.
    */
   private static double[] focusHole(double planeY) {
      if (!PlayerFocus.active()) {
         return null;
      }

      double tx = PlayerFocus.x();
      double ty = PlayerFocus.y();
      double tz = PlayerFocus.z();
      double cx = VoxyMapCameraController.cameraX();
      double cy = VoxyMapCameraController.cameraY();
      double cz = VoxyMapCameraController.cameraZ();
      if (planeY <= ty || cy <= planeY) {
         return null;
      }

      double k = (planeY - ty) / (cy - ty);
      double hx = tx + (cx - tx) * k;
      double hz = tz + (cz - tz) * k;
      double dist = Math.sqrt((hx - tx) * (hx - tx) + (planeY - ty) * (planeY - ty) + (hz - tz) * (hz - tz));
      double r = FocusCompositor.coneBase() + 1.5 + FocusCompositor.coneSlope() * dist;
      return new double[]{hx, hz, r};
   }

   /** Грани «честной» крышки без тех, что в дыре фокуса (плитка начинается в мире с (ox, oz)). */
   private static float[] withoutHole(float[] quads, double ox, double oz, double[] hole) {
      float[] out = new float[quads.length];
      int n = 0;
      double r2 = hole[2] * hole[2];
      for (int i = 0; i < quads.length; i += 7) {
         double dx = ox + quads[i] + 0.5 - hole[0];
         double dz = oz + quads[i + 1] + 0.5 - hole[1];
         if (dx * dx + dz * dz > r2) {
            System.arraycopy(quads, i, out, n, 7);
            n += 7;
         }
      }

      return n == quads.length ? quads : java.util.Arrays.copyOf(out, n);
   }

   /**
    * Кусок крышки (мировой угол wx, wz) — целиком или, если его задевает дыра фокуса, сеткой 64×64 без клеток в дыре.
    */
   private void submitCapHoled(
      net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext context, Tile tile, double wx, double wz, net.minecraft.world.phys.Vec3 cam,
      float y, int span, float u0, float v0, float uv, double[] hole
   ) {
      if (hole == null || wx + span < hole[0] - hole[2] || wx > hole[0] + hole[2] || wz + span < hole[1] - hole[2] || wz > hole[1] + hole[2]) {
         this.submitCap(context, tile, wx - cam.x, y, wz - cam.z, span, u0, v0, uv);
         return;
      }

      var mc = net.minecraft.client.Minecraft.getInstance();
      if (tile.id == null) {
         tile.id = net.minecraft.resources.Identifier.fromNamespaceAndPath("voxymapaddon", "map2d/cap" + capIds++);
         dev.aell.voxymapaddon.client.compat.DynamicTexture.register(tile.id, tile.texture);
      }

      int grid = 64;
      float cell = (float)span / grid;
      float cuv = uv / grid;
      float ox = (float)(wx - cam.x);
      float oz = (float)(wz - cam.z);
      double r2 = hole[2] * hole[2];
      context.submitNodeCollector().submitCustomGeometry(context.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.textPolygonOffset(tile.id), (pose, vc) -> {
         for (int j = 0; j < grid; j++) {
            for (int i = 0; i < grid; i++) {
               double dx = wx + (i + 0.5) * cell - hole[0];
               double dz = wz + (j + 0.5) * cell - hole[1];
               if (dx * dx + dz * dz <= r2) {
                  continue;
               }

               float x0 = ox + i * cell;
               float z0 = oz + j * cell;
               float uu = u0 + i * cuv;
               float vv = v0 + j * cuv;
               capVertex(vc, pose, x0, y, z0, uu, vv);
               capVertex(vc, pose, x0, y, z0 + cell, uu, vv + cuv);
               capVertex(vc, pose, x0 + cell, y, z0 + cell, uu + cuv, vv + cuv);
               capVertex(vc, pose, x0 + cell, y, z0, uu + cuv, vv);
            }
         }
      });
   }

   /**
    * Кусок плоскости крышки (u0, v0 … +uv текстуры плитки). Тип отрисовки — как у надписей на табличках: без направленного
    * света сущностей (у них яркость скакала от кадра к кадру — свет перенастраивают другие части кадра), с игровым светом
    * неба (день/ночь) и со сдвигом глубины к камере — на дальних расстояниях плоскость не «дерётся» с гранями Voxy.
    */
   private void submitCap(net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext context, Tile tile, double x, float y, double z, int span, float u0, float v0, float uv) {
      var mc = net.minecraft.client.Minecraft.getInstance();
      if (tile.id == null) {
         tile.id = net.minecraft.resources.Identifier.fromNamespaceAndPath("voxymapaddon", "map2d/cap" + capIds++);
         dev.aell.voxymapaddon.client.compat.DynamicTexture.register(tile.id, tile.texture);
      }

      float x0 = (float)x;
      float z0 = (float)z;
      float x1 = x0 + span;
      float z1 = z0 + span;
      float u1 = u0 + uv;
      float v1 = v0 + uv;
      context.submitNodeCollector().submitCustomGeometry(context.poseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.textPolygonOffset(tile.id), (pose, vc) -> {
         capVertex(vc, pose, x0, y, z0, u0, v0);
         capVertex(vc, pose, x0, y, z1, u0, v1);
         capVertex(vc, pose, x1, y, z1, u1, v1);
         capVertex(vc, pose, x1, y, z0, u1, v0);
      });
   }

   /** Сколько ближних плиток крышки рисовать «честными» блоками (каждая — до 16 тыс. граней за кадр). */
   private static final int HONEST_TILES = 12;
   private final Map<Key, float[]> honest = new HashMap<>();

   /**
    * Грани крышки плитки уровня 0: на каждый блок среза — его верхняя грань с текстурой из атласа и окраской биомом.
    * Плоский массив по 7 чисел на грань: x, z (внутри плитки), u0, v0, u1, v1, цвет. null — блоки ещё не посчитаны.
    */
   private float[] honestQuads(Key key, int slice, double priority) {
      float[] cached = this.honest.get(key);
      if (cached != null) {
         return cached;
      }

      Map2dEngine.CapCells cells = this.engine.capCells(key.tx(), key.tz(), slice, priority);
      if (cells == null) {
         return null;
      }

      var level = net.minecraft.client.Minecraft.getInstance().level;
      float[] out = new float[W * W * 7];
      int n = 0;
      for (int i = 0; i < W * W; i++) {
         net.minecraft.world.level.block.state.BlockState state = cells.states()[i];
         if (state == null || state.isAir() || level == null) {
            continue;
         }

         BlockTone.Info info = BlockTone.info(state, level, net.minecraft.core.BlockPos.ZERO);
         net.minecraft.client.renderer.texture.TextureAtlasSprite sprite = info.top();
         if (sprite == null) {
            continue;
         }

         int tint = cells.tints()[i];
         out[n++] = i % W;
         out[n++] = i / W;
         out[n++] = sprite.getU0();
         out[n++] = sprite.getV0();
         out[n++] = sprite.getU1();
         out[n++] = sprite.getV1();
         out[n++] = Float.intBitsToFloat(tint == -1 ? -1 : tint | 0xFF000000);
      }

      float[] quads = java.util.Arrays.copyOf(out, n);
      if (this.honest.size() > 64) {
         this.honest.clear();
      }

      this.honest.put(key, quads);
      return quads;
   }

   private void submitHonest(net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext context, float[] quads, double x, float y, double z) {
      float ox = (float)x;
      float oz = (float)z;
      context.submitNodeCollector().submitCustomGeometry(context.poseStack(),
         net.minecraft.client.renderer.rendertype.RenderTypes.textPolygonOffset(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS), (pose, vc) -> {
            for (int i = 0; i < quads.length; i += 7) {
               float x0 = ox + quads[i];
               float z0 = oz + quads[i + 1];
               float u0 = quads[i + 2];
               float v0 = quads[i + 3];
               float u1 = quads[i + 4];
               float v1 = quads[i + 5];
               int color = Float.floatToRawIntBits(quads[i + 6]);
               honestVertex(vc, pose, x0, y, z0, u0, v0, color);
               honestVertex(vc, pose, x0, y, z0 + 1.0F, u0, v1, color);
               honestVertex(vc, pose, x0 + 1.0F, y, z0 + 1.0F, u1, v1, color);
               honestVertex(vc, pose, x0 + 1.0F, y, z0, u1, v0, color);
            }
         });
   }

   private static void honestVertex(com.mojang.blaze3d.vertex.VertexConsumer vc, com.mojang.blaze3d.vertex.PoseStack.Pose pose, float x, float y, float z, float u, float v, int color) {
      vc.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setLight(net.minecraft.util.LightCoordsUtil.FULL_SKY);
   }

   private static void capVertex(com.mojang.blaze3d.vertex.VertexConsumer vc, com.mojang.blaze3d.vertex.PoseStack.Pose pose, float x, float y, float z, float u, float v) {
      vc.addVertex(pose, x, y, z).setColor(-1).setUv(u, v).setLight(net.minecraft.util.LightCoordsUtil.FULL_SKY);
   }

   private void upload(Tile tile) {
      int[] px = tile.pixels;
      tile.pixels = null;
      if (tile.texture == null) {
         tile.texture = new DynamicTexture(() -> "VoxyMap 2D tile", W, W, false);
      }

      NativeImage image = tile.texture.getPixels();
      // одно копирование в память картинки вместо 16 тысяч вызовов на плитку (загрузка идёт в кадре)
      // массив может быть общим с кэшем движка (обзорные плитки) — перекраска во временный буфер
      int[] abgr = this.uploadBuffer;
      for (int i = 0; i < px.length; i++) {
         abgr[i] = MinimapRenderer.argbToAbgr(px[i]);
      }

      org.lwjgl.system.MemoryUtil.memIntBuffer(image.getPointer(), W * W).put(abgr);
      tile.texture.upload();
      this.uploadsLeft--;
   }

   private static void release(Tile t) {
      if (t.id != null) {
         // зарегистрированную текстуру закрывает сам менеджер текстур
         dev.aell.voxymapaddon.client.compat.DynamicTexture.release(t.id);
      } else if (t.texture != null) {
         t.texture.close();
      }
   }

   private static double dist(Key key, int span, double cx, double cz) {
      double dx = key.tx() * (double)span + span / 2.0 - cx;
      double dz = key.tz() * (double)span + span / 2.0 - cz;
      return dx * dx + dz * dz;
   }

   /** Высота верха колонки по посчитанной поверхности; NaN — неизвестно. */
   public double topAt(double x, double z) {
      return this.engine.topAt(x, z);
   }

   private void evict() {
      if (this.tiles.size() <= MAX_TILES) {
         return;
      }

      List<Map.Entry<Key, Tile>> entries = new ArrayList<>(this.tiles.entrySet());
      entries.sort((a, b) -> Long.compare(a.getValue().usedAt, b.getValue().usedAt));
      int remove = this.tiles.size() - MAX_TILES;
      long newest = entries.get(entries.size() - 1).getValue().usedAt;
      for (int i = 0; i < remove && i < entries.size(); i++) {
         if (entries.get(i).getValue().usedAt == newest) {
            // нужные в этом же кадре не выкидываются: иначе их текстуры закрывались и создавались заново — крышка моргала
            break;
         }

         release(entries.get(i).getValue());

         this.tiles.remove(entries.get(i).getKey());
         this.wanted.remove(entries.get(i).getKey());
      }
   }

   void close() {
      for (Tile t : this.tiles.values()) {
         release(t);
      }

      this.tiles.clear();
      this.wanted.clear();
   }
}
