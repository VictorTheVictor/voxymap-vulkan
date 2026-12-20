package dev.aell.voxymapaddon.client.map;

import com.mojang.renderpearl.api.textures.GpuTextureView;

import com.mojang.blaze3d.platform.NativeImage;
import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.client.gui.MinimapLayoutScreen;
import dev.aell.voxymapaddon.client.gui.PlayerHeadIcon;
import dev.aell.voxymapaddon.client.gui.WaypointIcons;
import dev.aell.voxymapaddon.client.gui.WindowMapScreen;
import dev.aell.voxymapaddon.client.integration.LitematicaPlusBridge;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.GuiPipeline;
import dev.aell.voxymapaddon.client.compat.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap.Types;

public final class MinimapRenderer {
   private static final int GRID_CHUNKS = 33;
   private static final int TEXTURE_SIZE = 528;
   private static final float ZOOM_SCALE = 1.6F;
   private static final int MARGIN = 8;
   private static final int MIN_DISPLAY_SIZE = 64;
   private static final int MARKER_RADIUS = 2;
   private static final int WAYPOINT_ICON_SIZE = 9;
   private static final int MOB_MARKER_RADIUS = 1;
   private static final int PLAYER_HEAD_SIZE = 8;
   private static final int MOB_ICON_MAX = 12;
   private static final int PASSIVE_OUTLINE = -535817192;
   private static final int[][] OUTLINE_OFFSETS = new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
   private static final double OFFSCREEN_EDGE_INSET = 9.0;
   private static final int INFO_LINE_HEIGHT = 10;
   private static final int EFFECT_ROW_HEIGHT = 26;
   private static final int BACKGROUND_COLOR = dev.aell.voxymapaddon.client.ui.Ui.PANEL;
   private static final int FRAME_COLOR = dev.aell.voxymapaddon.client.ui.Ui.EDGE;
   private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("voxymapaddon", "minimap_dynamic");
   private static final double MAX_BLIT_RADIUS = 252.0;
   private static final int Y_REFRESH_THRESHOLD_BLOCKS = 8;
   private static final int TILE_RETENTION_RADIUS_CHUNKS = 33;
   private static final long MISSING_TILE_RETRY_MILLIS = 500L;
   /** Страховочный обход (свет и то, что прошло мимо пометок): раз в секунду чанк игрока и пара видимых плиток. */
   private static final long SWEEP_MILLIS = 1000L;
   private static final int SWEEP_TILES = 2;
   /** Повтор, когда очередь фонового расчёта была полна. */
   private static final long BUSY_RETRY_MILLIS = 50L;
   private static final double HEIGHT_HINT_BLOCKS = 3.0;
   private static final double NEAR_Y_BLOCKS = 24.0;
   private static final double FAR_Y_BLOCKS = 64.0;
   private static final int FAR_Y_ALPHA = 80;
   private static final int UNLOADED_CHUNK_HINT_COLOR = 1090498560;
   private static final int[] TILE_ORDER = centerOutOrder(33);
   /** Место плитки окна в порядке «от центра»: индекс окна → позиция в TILE_ORDER. */
   private static final int[] TILE_POSITION = inverse(TILE_ORDER);
   private static final MinimapTileCache TILES = new MinimapTileCache();
   private static DynamicTexture texture;
   private static int centerChunkX = Integer.MIN_VALUE;
   private static int centerChunkZ = Integer.MIN_VALUE;
   private static int lastRebuildPlayerY = Integer.MIN_VALUE;
   private static ResourceKey<Level> lastDimension = null;
   private static MinimapRenderer.TileLook lastLook = null;
   private static Level lastLevel = null;
   private static boolean hasMissingTiles = false;
   private static long nextRetryAtMillis = 0L;
   private static MinimapTileCache.ScanMode lastMode = null;
   private static int refreshCursor = 0;
   private static int visibleTileCount = TILE_ORDER.length;
   /** Сколько плиток от центра считаются: видимые с запасом на зажатое увеличение миникарты. */
   private static int requestCount = TILE_ORDER.length;
   /** Чанки, где поменялись блоки или свет (из миксина мира), — их плитки пересчитываются. */
   private static final Set<Long> DIRTY = ConcurrentHashMap.newKeySet();
   private static final LongArrayList ARRIVED = new LongArrayList();
   /** Пока миникарта скрыта, пометки копятся (Bobby грузит тысячи чанков): сверх предела проще пересчитать всё. */
   private static final int DIRTY_LIMIT = 8192;
   private static volatile boolean dirtyOverflow;
   private static long nextBackgroundRefreshAtMillis = 0L;
   private static final boolean[] missingMask = new boolean[1089];
   private static volatile boolean hudHookFired = false;
   static final int[] MOSAIC = new int[528 * 528];
   private static int displayLevel;
   private static double renderPx;
   private static double renderPy;
   private static double renderPz;
   private static float renderPartial;
   private static float shiftX;
   private static float shiftY;
   private static int lastDisplaySize = 128;
   private static MinimapPlacement.Placement lastPlacement;
   private static long lastPlacementNanos;
   private static int terrainTint = -1;
   private static float backgroundAlpha = 1.0F;

   private MinimapRenderer() {
   }

   public static void extract(GuiGraphicsExtractor g, Minecraft minecraft) {
      hudHookFired = true;
      dev.aell.voxymapaddon.client.debug.FrameProbe.frame();
      if (VoxyMapSettings.minimapEnabled()
         && ServerRules.minimapAllowed()
         && minecraft.level != null
         && minecraft.player != null
         && !VoxyMapCameraController.isActive()
         && !minecraft.gui.hud.isHidden()
         && !hiddenByScreen(minecraft)) {
         Player player = minecraft.player;
         Level level = minecraft.level;
         renderPartial = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
         renderPx = Mth.lerp((double)renderPartial, player.xo, player.getX());
         renderPy = Mth.lerp((double)renderPartial, player.yo, player.getY());
         renderPz = Mth.lerp((double)renderPartial, player.zo, player.getZ());
         int playerChunkX = Math.floorDiv((int)Math.floor(player.getX()), 16);
         int playerChunkZ = Math.floorDiv((int)Math.floor(player.getZ()), 16);
         int playerY = (int)Math.floor(player.getY());
         ResourceKey<Level> dimension = level.dimension();
         ensureTexture(minecraft);
         TILES.bindLevel(level);
         double scale = VoxyMapSettings.minimapPixelsPerBlock();
         List<MinimapInfo.Line> lines = MinimapInfo.lines(minecraft);
         int infoHeight = lines.isEmpty() ? 0 : 7 + lines.size() * 10;
         VoxyMapSettings.MinimapCorner corner = VoxyMapSettings.minimapCorner();
         int topOffset = corner == VoxyMapSettings.MinimapCorner.TOP_RIGHT ? effectOffset(player) : 0;
         int baseSize = VoxyMapClient.isMinimapZoomHeld() ? Math.round(VoxyMapSettings.minimapSize().pixels() * 1.6F) : VoxyMapSettings.minimapSize().pixels();
         int displaySize = fitSize(baseSize, g.guiWidth() - 16, g.guiHeight() - 16 - infoHeight - topOffset);
         lastDisplaySize = displaySize;
         boolean circle = VoxyMapSettings.minimapShape() == VoxyMapSettings.MinimapShape.CIRCLE;
         double rotation = 0.0;
         if (VoxyMapSettings.minimapRotates()) {
            double dirX = PlayerViewConeGeometry.directionX(player.getViewYRot(renderPartial));
            double dirZ = PlayerViewConeGeometry.directionZ(player.getViewYRot(renderPartial));
            rotation = Math.atan2(-dirX, -dirZ);
         }

         double worldRadius = displaySize / 2.0 / scale;
         double diagonalFactor = rotation != 0.0 && !circle ? 1.4143 : 1.0;
         double blitRadius = Math.min(worldRadius * diagonalFactor, 252.0);
         visibleTileCount = visibleTileCount(blitRadius);
         int wantedCount = visibleTileCount(Math.min(blitRadius * ZOOM_SCALE + 32.0, MAX_BLIT_RADIUS));
         boolean changedReach = wantedCount != requestCount;
         requestCount = wantedCount;
         ClientLevel clientLevel = (ClientLevel)level;
         boolean ceiling = level.dimensionType().hasCeiling();
         // большая карта в режиме слоёв/пещер — миникарта показывает тот же срез (если включено в настройках)
         // сервер мог запретить карту пещер (честная игра) — тогда только поверхность
         boolean cavesAllowed = ServerRules.cavesAllowed(level.dimension().equals(Level.NETHER));
         boolean followLayers = cavesAllowed && VoxyMapSettings.minimapFollowsMap() && MapViewState.layers;
         boolean followCave = cavesAllowed && VoxyMapSettings.minimapFollowsMap() && MapViewState.cave && !MapViewState.layers;
         int caveStart = !cavesAllowed ? TerrainTone.NO_CAVE : followLayers || followCave ? MapViewState.effectiveSlice(clientLevel, renderPy) : switch (VoxyMapSettings.caveMode()) {
            case AUTO -> TerrainTone.caveStart(clientLevel, renderPx, renderPy, renderPz);
            case OFF -> ceiling ? TerrainTone.caveStart(clientLevel, renderPx, renderPy, renderPz) : TerrainTone.NO_CAVE;
            case ALWAYS -> (int)Math.floor(renderPy) + 4;
         };
         MinimapTileCache.ScanMode mode = followLayers
            ? MinimapTileCache.ScanMode.LAYERS
            : caveStart == TerrainTone.NO_CAVE ? MinimapTileCache.ScanMode.SURFACE : MinimapTileCache.ScanMode.CAVE;
         if (mode != MinimapTileCache.ScanMode.SURFACE) {
            playerY = caveStart;
         }

         ShadeEnv xmEnv = TerrainTone.environment(clientLevel, caveStart);
         TILES.setEnvironment(xmEnv);
         int level0 = TerrainTone.displayLevel(clientLevel, xmEnv.levels());
         boolean changedLight = level0 != displayLevel;
         displayLevel = level0;
         MinimapRenderer.TileLook look = new MinimapRenderer.TileLook(
            VoxyMapSettings.minimapColors(),
            VoxyMapSettings.mapOverlays(),
            VoxyMapSettings.overlayShown(MapOverlay.SLIME_CHUNKS) ? MinimapOverlays.slimeSeed(level) : null
         );
         boolean changedColors = !look.equals(lastLook) || dirtyOverflow;
         dirtyOverflow = false;
         if (changedColors) {
            TILES.clear();
            lastLook = look;
         }

         boolean changedPosition = centerChunkX != playerChunkX || centerChunkZ != playerChunkZ;
         boolean changedWorld = !dimension.equals(lastDimension) || level != lastLevel;
         boolean changedMode = mode != lastMode;
         boolean movedVertically = mode != MinimapTileCache.ScanMode.SURFACE && playerY != lastRebuildPlayerY;
         long now = System.currentTimeMillis();
         ARRIVED.clear();
         TILES.drain(ARRIVED::add);
         if (changedPosition || changedWorld || changedMode || movedVertically || changedColors || changedLight || changedReach) {
            lastDimension = dimension;
            lastLevel = level;
            lastMode = mode;
            lastRebuildPlayerY = playerY;
            rebuild(level, playerChunkX, playerChunkZ, mode, playerY, MinimapRenderer.Refresh.FULL_WINDOW);
         } else {
            paintArrived(mode, lastRebuildPlayerY);
            markDirtyTiles(now);
            if (hasMissingTiles && now >= nextRetryAtMillis) {
               rebuild(level, centerChunkX, centerChunkZ, mode, lastRebuildPlayerY, MinimapRenderer.Refresh.MISSING);
            } else if (now >= nextBackgroundRefreshAtMillis) {
               nextBackgroundRefreshAtMillis = now + SWEEP_MILLIS;
               rebuild(level, centerChunkX, centerChunkZ, mode, lastRebuildPlayerY, MinimapRenderer.Refresh.SWEEP);
            }
         }

         MinimapPlacement.Placement placement = MinimapPlacement.place(
            g.guiWidth(), g.guiHeight(), displaySize, infoHeight, corner, VoxyMapSettings.minimapX(), VoxyMapSettings.minimapY(), topOffset
         );
         lastPlacement = placement;
         lastPlacementNanos = System.nanoTime();
         int screenX = placement.x();
         int screenY = placement.y();
         float opacity = VoxyMapSettings.minimapOpacity().alpha();
         boolean xaeroColours = VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.TEXTURES;
         double brightness = !xaeroColours && mode == MinimapTileCache.ScanMode.SURFACE && level.dimensionType().hasSkyLight() && VoxyMapSettings.minimapNightShading()
            ? MinimapPlacement.nightBrightness(level.getSkyDarken())
            : 1.0;
         terrainTint = MapColorMath.scale(Math.round(opacity * 255.0F) << 24 | 16777215, brightness);
         backgroundAlpha = opacity;
         MinimapRenderer.View view = new MinimapRenderer.View(
            screenX, screenY, displaySize, screenX + displaySize / 2, screenY + displaySize / 2, scale, Math.cos(rotation), Math.sin(rotation), circle
         );
         drawBackground(g, view);
         long t3d = System.nanoTime();
         boolean voxy3d = VoxyMapSettings.minimap3D() && drawVoxyTerrain(g, minecraft, view, player, worldRadius);
         if (voxy3d) {
            dev.aell.voxymapaddon.client.debug.FrameProbe.minimap(System.nanoTime() - t3d);
         }
         if (!voxy3d) {
            drawTerrain(g, view, player, blitRadius, rotation);
         }
         g.enableScissor(screenX, screenY, screenX + displaySize, screenY + displaySize);
         if (voxy3d) {
            // метки радара и точек пути проходят через ту же 3D-камеру, что и рельеф
            drawRoute3D(g, view);
            projected3D = true;
            try {
               drawMarkers(g, minecraft, view, worldRadius);
            } finally {
               projected3D = false;
            }
         } else {
            drawChunkGrid(g, player, view, worldRadius);
            drawRoute(g, view);
            drawMarkers(g, minecraft, view, worldRadius);
         }
         drawCardinalLetters(g, minecraft, view);
         g.disableScissor();
         drawFrame(g, view);
         int barY = placement.infoAbove() ? screenY - infoHeight : screenY + displaySize + 3;
         drawInfoBar(g, minecraft, lines, placement.anchorRight() ? screenX + displaySize + 2 : screenX - 2, barY, displaySize + 4, placement.anchorRight());
      }
   }

   private static final float VOXY_PITCH = 50.0F;
   private static final float VOXY_FOV = 60.0F;

   /**
    * Experimental 3D minimap: Voxy renders its own viewport from a tilted camera orbiting the player,
    * and the frame is blitted into the minimap shape. False when Voxy cannot render (no Voxy, shaders, GL failure).
    */
   private static boolean drawVoxyTerrain(GuiGraphicsExtractor g, Minecraft minecraft, MinimapRenderer.View view, Player player, double worldRadius) {
      if (WindowMapRenderer.status() != WindowMapRenderer.Status.READY) {
         return false;
      }
      float yaw = VoxyMapSettings.minimapRotates() ? player.getViewYRot(renderPartial) : 180.0F;
      double yawRad = Math.toRadians(yaw);
      double pitchRad = Math.toRadians(VOXY_PITCH);
      double fx = -Math.sin(yawRad) * Math.cos(pitchRad);
      double fy = -Math.sin(pitchRad);
      double fz = Math.cos(yawRad) * Math.cos(pitchRad);
      // половина высоты кадра в центре ≈ радиус плоской миникарты, чтобы масштаб зума остался знакомым
      double range = Math.max(24.0, worldRadius * 1.1 / Math.tan(Math.toRadians(VOXY_FOV / 2.0)));
      double cx = renderPx;
      double cy = renderPy + 1.0;
      double cz = renderPz;
      VoxyMapCameraController.Pose pose = new VoxyMapCameraController.Pose(cx - fx * range, cy - fy * range, cz - fz * range, yaw, VOXY_PITCH, VOXY_FOV);
      int guiScale = Math.max(1, minecraft.getWindow().getGuiScale());
      int pixels = view.size() * guiScale;
      if (!WindowMapRenderer.render(WindowMapRenderer.MINIMAP, pose, pixels, pixels)) {
         return false;
      }
      GpuTextureView color = WindowMapRenderer.colorView(WindowMapRenderer.MINIMAP);
      if (color == null) {
         return false;
      }
      int x0 = view.screenX();
      int y0 = view.screenY();
      int x1 = x0 + view.size();
      int y1 = y0 + view.size();
      if (!view.circle()) {
         g.blit(color, WindowMapRenderer.sampler(), x0, y0, x1, y1, 0.0F, 1.0F, 1.0F, 0.0F);
      } else {
         double radius = view.radius();
         for (int row = 0; row < view.size(); row++) {
            double half = halfChord(radius, row + 0.5 - radius);
            if (!(half <= 0.0)) {
               int y = y0 + row;
               g.enableScissor((int)Math.floor(view.centerX() - half), y, (int)Math.ceil(view.centerX() + half), y + 1);
               g.blit(color, WindowMapRenderer.sampler(), x0, y0, x1, y1, 0.0F, 1.0F, 1.0F, 0.0F);
               g.disableScissor();
            }
         }
      }
      return true;
   }

   /** Цвет мозаики миникарты в точке мира (ARGB, 0 — нет данных или вне окна); для самотеста. */
   public static int mosaicAt(int x, int z) {
      int mx = x - (centerChunkX - 16 << 4);
      int mz = z - (centerChunkZ - 16 << 4);
      return mx >= 0 && mx < 528 && mz >= 0 && mz < 528 ? MOSAIC[mz * 528 + mx] : 0;
   }

   public static boolean hudHookFired() {
      return hudHookFired;
   }

   public static int lastDisplaySize() {
      return lastDisplaySize;
   }

   /** Где миникарта нарисована в последний раз; null, если её давно не рисовали (скрыта или выключена). */
   public static MinimapPlacement.Placement lastPlacement() {
      return System.nanoTime() - lastPlacementNanos < 200_000_000L ? lastPlacement : null;
   }

   /** Выход из мира: сбрасываем плитки, строки информации и модели руды, чтобы не держать старый мир. */
   public static void forgetLevel() {
      lastLevel = null;
      TILES.forget();
      MinimapInfo.forgetLevel();
      OreMaskController.forgetModels();
   }

   public static boolean hiddenByScreen(Minecraft minecraft) {
      Screen screen = minecraft.gui.screen();
      if (screen == null || screen instanceof ChatScreen || screen instanceof MinimapLayoutScreen) {
         return false;
      } else if (screen instanceof WindowMapScreen) {
         return true;
      } else {
         return switch (VoxyMapSettings.minimapScreenVisibility()) {
            case ALWAYS -> false;
            case HIDE_IN_INVENTORIES -> screen instanceof AbstractContainerScreen;
            case HIDE_IN_ALL_SCREENS -> true;
         };
      }
   }

   static int fitSize(int wanted, int maxWidth, int maxHeight) {
      return Math.max(64, Math.min(wanted, Math.min(maxWidth, maxHeight)));
   }

   private static int effectOffset(Player player) {
      boolean beneficial = false;
      boolean harmful = false;

      for (MobEffectInstance effect : player.getActiveEffects()) {
         if (effect.showIcon()) {
            if (((MobEffect)effect.getEffect().value()).isBeneficial()) {
               beneficial = true;
            } else {
               harmful = true;
            }
         }
      }

      return (beneficial ? 26 : 0) + (harmful ? 26 : 0);
   }

   private static void drawBackground(GuiGraphicsExtractor g, MinimapRenderer.View view) {
      if (!view.circle() && dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla()) {
         dev.aell.voxymapaddon.client.ui.style.UiStyles.current().minimapBack(g, view.screenX() - 2, view.screenY() - 2, view.size() + 4, view.size() + 4, backgroundColor(), 1.0F);
      } else if (!view.circle()) {
         dev.aell.voxymapaddon.client.ui.Shape.fill(
            g, view.screenX() - 2, view.screenY() - 2, view.size() + 4, view.size() + 4, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, backgroundColor()
         );
      } else {
         drawDisc(g, view.centerX(), view.centerY(), view.radius() + 1.0, 0.0, backgroundColor());
      }
   }

   private static void drawFrame(GuiGraphicsExtractor g, MinimapRenderer.View view) {
      boolean vanilla = dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla();
      if (!view.circle() && vanilla) {
         dev.aell.voxymapaddon.client.ui.style.UiStyles.current().minimapFrame(g, view.screenX() - 2, view.screenY() - 2, view.size() + 4, view.size() + 4, 1.0F);
      } else if (view.circle() && vanilla) {
         // ваниль: чёрная кромка и серая внутренняя линия, как у рамки подсказки
         drawDisc(g, view.centerX(), view.centerY(), view.radius() + 2.0, view.radius(), -16777216);
         drawDisc(g, view.centerX(), view.centerY(), view.radius() + 1.5, view.radius() + 0.5, -7631989);
      } else if (!view.circle()) {
         dev.aell.voxymapaddon.client.ui.Shape.stroke(
            g, view.screenX() - 2, view.screenY() - 2, view.size() + 4, view.size() + 4, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE
         );
      } else {
         drawDisc(g, view.centerX(), view.centerY(), view.radius() + 2.0, view.radius(), dev.aell.voxymapaddon.client.ui.Ui.PANEL_DEEP);
         drawDisc(g, view.centerX(), view.centerY(), view.radius() + 1.5, view.radius() + 0.5, dev.aell.voxymapaddon.client.ui.Ui.EDGE);
      }
   }

   private static void drawDisc(GuiGraphicsExtractor g, int centerX, int centerY, double outer, double inner, int color) {
      int top = (int)Math.floor(centerY - outer);
      int bottom = (int)Math.ceil(centerY + outer);

      for (int y = top; y < bottom; y++) {
         double dy = y + 0.5 - centerY;
         double outerHalf = halfChord(outer, dy);
         if (!(outerHalf <= 0.0)) {
            double innerHalf = halfChord(inner, dy);
            int outerLeft = (int)Math.round(centerX - outerHalf);
            int outerRight = (int)Math.round(centerX + outerHalf);
            if (innerHalf <= 0.0) {
               g.fill(outerLeft, y, outerRight, y + 1, color);
            } else {
               int innerLeft = (int)Math.round(centerX - innerHalf);
               int innerRight = (int)Math.round(centerX + innerHalf);
               g.fill(outerLeft, y, innerLeft, y + 1, color);
               g.fill(innerRight, y, outerRight, y + 1, color);
            }
         }
      }
   }

   private static int backgroundColor() {
      int base = dev.aell.voxymapaddon.client.ui.style.UiStyles.current().vanilla() ? -267386864 : dev.aell.voxymapaddon.client.ui.Ui.PANEL; // ваниль: фон подсказки 0xF0100010
      return scaleAlpha(base, Math.round(backgroundAlpha * 255.0F));
   }

   static double halfChord(double radius, double offset) {
      double squared = radius * radius - offset * offset;
      return squared > 0.0 ? Math.sqrt(squared) : 0.0;
   }

   private static void drawTerrain(GuiGraphicsExtractor g, MinimapRenderer.View view, Player player, double blitRadius, double rotation) {
      int sourceSize = 2 * ((int)Math.ceil(blitRadius) + 1);
      int screenSize = (int)Math.round(sourceSize * view.scale());
      double originX = centerChunkX - 16 << 4;
      double originZ = centerChunkZ - 16 << 4;
      double exactU = renderPx - sourceSize / 2.0 - originX;
      double exactV = renderPz - sourceSize / 2.0 - originZ;
      float u = (float)Math.floor(exactU);
      float v = (float)Math.floor(exactV);
      // дробная часть сдвига идёт матрицей, а не выборкой текстуры: карта едет плавно, а не по блокам
      shiftX = (float)((exactU - u) * view.scale());
      shiftY = (float)((exactV - v) * view.scale());
      int blitX = view.centerX() - screenSize / 2;
      int blitY = view.centerY() - screenSize / 2;
      if (!view.circle()) {
         g.enableScissor(view.screenX(), view.screenY(), view.screenX() + view.size(), view.screenY() + view.size());
         blitTerrain(g, view, blitX, blitY, u, v, screenSize, sourceSize, rotation);
         g.disableScissor();
      } else {
         double radius = view.radius();

         for (int row = 0; row < view.size(); row++) {
            double half = halfChord(radius, row + 0.5 - radius);
            if (!(half <= 0.0)) {
               int y = view.screenY() + row;
               g.enableScissor((int)Math.floor(view.centerX() - half), y, (int)Math.ceil(view.centerX() + half), y + 1);
               blitTerrain(g, view, blitX, blitY, u, v, screenSize, sourceSize, rotation);
               g.disableScissor();
            }
         }
      }
   }

   private static void blitTerrain(
      GuiGraphicsExtractor g, MinimapRenderer.View view, int blitX, int blitY, float u, float v, int screenSize, int sourceSize, double rotation
   ) {
      if (VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.TEXTURES) {
         MinimapCanvas.draw(
            g, Minecraft.getInstance(), MOSAIC, centerChunkX - 16 << 4, centerChunkZ - 16 << 4, renderPx, renderPz, sourceSize / 2, view.scale(),
            view.centerX(), view.centerY(), rotation, backgroundAlpha
         );
         return;
      }

      g.pose().pushMatrix();
      if (rotation != 0.0) {
         g.pose().translate(view.centerX(), view.centerY());
         g.pose().rotate((float)rotation);
         g.pose().translate(-view.centerX(), -view.centerY());
      }

      g.pose().translate(-shiftX, -shiftY);
      g.blit(GuiPipeline.TEXTURED, TEXTURE_ID, blitX, blitY, u, v, screenSize, screenSize, sourceSize, sourceSize, 528, 528, terrainTint);
      g.pose().popMatrix();
   }

   private static void drawInfoBar(
      GuiGraphicsExtractor g, Minecraft minecraft, List<MinimapInfo.Line> lines, int anchorX, int y, int minWidth, boolean anchorRight
   ) {
      if (!lines.isEmpty()) {
         int width = minWidth;

         for (MinimapInfo.Line line : lines) {
            width = Math.max(width, minecraft.font.width(line.text()) + 10);
         }

         int x = anchorRight ? anchorX - width : anchorX;
         int h = 6 + lines.size() * 10;
         dev.aell.voxymapaddon.client.ui.style.UiStyle st = dev.aell.voxymapaddon.client.ui.style.UiStyles.current();
         if (st.vanilla()) {
            // ваниль: F3-стиль, у каждой строки своя плашка, белый текст (опасное — красным)
            for (int i = 0; i < lines.size(); i++) {
               MinimapInfo.Line line = lines.get(i);
               int color = line.color() == dev.aell.voxymapaddon.client.ui.Ui.DANGER ? -43691 : line.color() == dev.aell.voxymapaddon.client.ui.Ui.TEXT_2 ? -5592406 : -1;
               st.infoLine(g, minecraft.font, net.minecraft.network.chat.Component.literal(line.text()), x + width / 2, y + 4 + i * 10, color, 1.0F);
            }
            return;
         }
         dev.aell.voxymapaddon.client.ui.Shape.fill(g, x, y, width, h, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, dev.aell.voxymapaddon.client.ui.Ui.PANEL);
         dev.aell.voxymapaddon.client.ui.Shape.stroke(g, x, y, width, h, dev.aell.voxymapaddon.client.ui.Ui.R_CARD, 1.0F, dev.aell.voxymapaddon.client.ui.Ui.EDGE);

         for (int i = 0; i < lines.size(); i++) {
            MinimapInfo.Line line = lines.get(i);
            g.centeredText(minecraft.font, line.text(), x + width / 2, y + 4 + i * 10, line.color());
         }
      }
   }

   static int coord(double value) {
      return (int)Math.floor(value);
   }

   private static void ensureTexture(Minecraft minecraft) {
      if (texture == null) {
         texture = new DynamicTexture(() -> "VoxyMap minimap", 528, 528, false);
         dev.aell.voxymapaddon.client.compat.DynamicTexture.register(TEXTURE_ID, texture);
      }
   }

   static int[] centerOutOrder(int gridChunks) {
      int half = gridChunks / 2;
      Integer[] order = new Integer[gridChunks * gridChunks];

      for (int i = 0; i < order.length; i++) {
         order[i] = i;
      }

      Arrays.sort(order, (a, b) -> Integer.compare(distanceSquared(a, gridChunks, half), distanceSquared(b, gridChunks, half)));
      return Arrays.stream(order).mapToInt(Integer::intValue).toArray();
   }

   private static int[] inverse(int[] order) {
      int[] position = new int[order.length];
      for (int i = 0; i < order.length; i++) {
         position[order[i]] = i;
      }

      return position;
   }

   private static int distanceSquared(int index, int gridChunks, int half) {
      int cx = index % gridChunks - half;
      int cz = index / gridChunks - half;
      return cx * cx + cz * cz;
   }

   private static int visibleTileCount(double blitRadiusBlocks) {
      int chunkRadius = (int)Math.ceil(blitRadiusBlocks / 16.0) + 1;
      int limit = chunkRadius * chunkRadius * 2;
      int half = 16;
      int count = 0;

      for (int index : TILE_ORDER) {
         if (distanceSquared(index, 33, half) > limit) {
            break;
         }

         count++;
      }

      return Math.max(1, count);
   }

   /**
    * Окно 33×33 плиток. FULL_WINDOW — окно сдвинулось или сменился вид: мозаика перекладывается из кэша целиком,
    * недостающие плитки уходят в фоновый расчёт. MISSING — повторить запросы недостающих. SWEEP — пересчитать
    * чанк игрока и пару видимых плиток по кругу. Сам расчёт идёт в фоне, готовое рисует {@link #paintArrived}.
    */
   private static void rebuild(Level level, int chunkX, int chunkZ, MinimapTileCache.ScanMode mode, int playerY, MinimapRenderer.Refresh refresh) {
      centerChunkX = chunkX;
      centerChunkZ = chunkZ;
      TILES.focus(chunkX, chunkZ, 16);
      boolean full = refresh == MinimapRenderer.Refresh.FULL_WINDOW;
      NativeImage pixels = full ? classicPixels() : null;
      int half = 16;
      int tileSize = 16;
      int sweepStart = refreshCursor % visibleTileCount;
      if (refresh == MinimapRenderer.Refresh.SWEEP) {
         refreshCursor = (sweepStart + SWEEP_TILES) % visibleTileCount;
      }

      boolean busy = false;
      boolean missing = false;
      for (int position = 0; position < TILE_ORDER.length; position++) {
         int index = TILE_ORDER[position];
         int cx = index % 33 - half;
         int cz = index / 33 - half;
         boolean isPlayerChunk = cx == 0 && cz == 0;
         boolean inSweep = position < visibleTileCount && Math.floorMod(position - sweepStart, visibleTileCount) < SWEEP_TILES;
         boolean selected = switch (refresh) {
            case FULL_WINDOW -> true;
            case MISSING -> missingMask[index];
            case SWEEP -> isPlayerChunk || inSweep;
         };
         if (selected) {
            int tileX = chunkX + cx;
            int tileZ = chunkZ + cz;
            boolean wanted = position < requestCount;
            boolean fresh = TILES.isFreshFor(tileX, tileZ, mode, playerY);
            if (wanted && (!fresh || refresh == MinimapRenderer.Refresh.SWEEP)) {
               busy |= TILES.request(level, tileX, tileZ, mode, playerY) == MinimapTileCache.BUSY;
            }

            missingMask[index] = wanted && !fresh;
            if (full) {
               int[][] tile = TILES.cached(tileX, tileZ);
               paintTile(pixels, (cx + half) * tileSize, (cz + half) * tileSize, tileSize, tile == null ? null : tile[Math.min(displayLevel, tile.length - 1)]);
            }
         }

         missing |= missingMask[index];
      }

      if (full) {
         TILES.retainWithin(chunkX, chunkZ, 33);
         finishPaint();
      }

      hasMissingTiles = missing;
      if (refresh != MinimapRenderer.Refresh.SWEEP || busy) {
         nextRetryAtMillis = System.currentTimeMillis() + (busy ? BUSY_RETRY_MILLIS : 500L);
      }
   }

   /** Дорисовать плитки, досчитанные в фоне с прошлого кадра. */
   private static void paintArrived(MinimapTileCache.ScanMode mode, int playerY) {
      if (ARRIVED.isEmpty()) {
         return;
      }

      NativeImage pixels = classicPixels();
      boolean painted = false;
      for (int i = 0; i < ARRIVED.size(); i++) {
         long key = ARRIVED.getLong(i);
         int tileX = MinimapTileCache.keyX(key);
         int tileZ = MinimapTileCache.keyZ(key);
         int cx = tileX - centerChunkX + 16;
         int cz = tileZ - centerChunkZ + 16;
         if (cx < 0 || cx >= 33 || cz < 0 || cz >= 33) {
            continue;
         }

         int[][] tile = TILES.cached(tileX, tileZ);
         if (tile == null) {
            continue;
         }

         paintTile(pixels, cx * 16, cz * 16, 16, tile[Math.min(displayLevel, tile.length - 1)]);
         missingMask[cz * 33 + cx] = TILE_POSITION[cz * 33 + cx] < requestCount && !TILES.isFreshFor(tileX, tileZ, mode, playerY);
         painted = true;
      }

      if (painted) {
         finishPaint();
      }
   }

   /**
    * Блоки или свет в чанке поменялись (вызывается из миксина мира, основной поток). Плитка зависит и от соседей
    * с севера и запада (тени склонов), поэтому край чанка задевает и плитку южнее/восточнее.
    */
   public static void blockChanged(int x, int z) {
      int cx = x >> 4;
      int cz = z >> 4;
      boolean east = (x & 15) == 15;
      boolean south = (z & 15) == 15;
      markDirty(cx, cz);
      if (east) {
         markDirty(cx + 1, cz);
      }

      if (south) {
         markDirty(cx, cz + 1);
      }

      if (east && south) {
         markDirty(cx + 1, cz + 1);
      }
   }

   public static void markDirty(int chunkX, int chunkZ) {
      if (texture == null || dirtyOverflow) {
         return;
      }

      if (DIRTY.size() >= DIRTY_LIMIT) {
         dirtyOverflow = true;
         DIRTY.clear();
         return;
      }

      DIRTY.add(MinimapTileCache.key(chunkX, chunkZ));
   }

   /** Помеченные плитки устаревают (картинка остаётся) и попадают в повтор недостающих. */
   private static void markDirtyTiles(long now) {
      if (DIRTY.isEmpty()) {
         return;
      }

      Iterator<Long> it = DIRTY.iterator();
      while (it.hasNext()) {
         long key = it.next();
         it.remove();
         int tileX = MinimapTileCache.keyX(key);
         int tileZ = MinimapTileCache.keyZ(key);
         TILES.invalidate(tileX, tileZ);
         int cx = tileX - centerChunkX + 16;
         int cz = tileZ - centerChunkZ + 16;
         if (cx >= 0 && cx < 33 && cz >= 0 && cz < 33 && TILE_POSITION[cz * 33 + cx] < requestCount) {
            missingMask[cz * 33 + cx] = true;
            hasMissingTiles = true;
            // правки идут пачками (взрыв, поток воды): собрать их за 100 мс и посчитать один раз
            nextRetryAtMillis = Math.min(nextRetryAtMillis, now + 100L);
         }
      }
   }

   /** Текстура классического режима; в режиме текстур карта рисуется полотном из MOSAIC, и её не трогаем. */
   private static NativeImage classicPixels() {
      return VoxyMapSettings.minimapColors() == VoxyMapSettings.MinimapColors.TEXTURES ? null : texture.getPixels();
   }

   private static void finishPaint() {
      if (VoxyMapSettings.minimapColors() != VoxyMapSettings.MinimapColors.TEXTURES) {
         texture.upload();
      }

      MinimapCanvas.markStale();
   }

   private static void paintTile(NativeImage pixels, int baseX, int baseY, int tileSize, int[] tile) {
      for (int ty = 0; ty < tileSize; ty++) {
         int row = (baseY + ty) * 528 + baseX;
         if (tile != null) {
            System.arraycopy(tile, ty * tileSize, MOSAIC, row, tileSize);
         } else {
            for (int tx = 0; tx < tileSize; tx++) {
               MOSAIC[row + tx] = (tx + ty & 3) == 0 ? 1090498560 : 0;
            }
         }

         if (pixels != null) {
            for (int tx = 0; tx < tileSize; tx++) {
               pixels.setPixelABGR(baseX + tx, baseY + ty, argbToAbgr(MOSAIC[row + tx]));
            }
         }
      }
   }

   static int argbToAbgr(int argb) {
      int a = argb >>> 24 & 0xFF;
      int r = argb >>> 16 & 0xFF;
      int gr = argb >>> 8 & 0xFF;
      int b = argb & 0xFF;
      return a << 24 | b << 16 | gr << 8 | r;
   }

   private static void drawMarkers(GuiGraphicsExtractor g, Minecraft minecraft, MinimapRenderer.View view, double worldRadius) {
      Player player = minecraft.player;
      boolean heads = MinimapHeads.shown(minecraft);
      // сервер мог запретить радар (честная игра)
      boolean radar = ServerRules.radarAllowed();
      List<MobMarkerCache.MobSnapshot> mobs = radar ? MobMarkerCache.snapshot() : List.of();

      for (RadarCategory category : RadarCategory.MARKER_DRAW_ORDER) {
         if (VoxyMapSettings.radarShows(category)) {
            int radius = category == RadarCategory.ITEMS ? 0 : 1;

            for (MobMarkerCache.MobSnapshot mob : mobs) {
               if (mob.category() == category) {
                  double[] at = mob.positionAt(renderPartial);
                  double[] spot = place(view, at[0], at[1], at[2]);
                  if (spot == null) {
                     continue;
                  }
                  double ex = spot[0];
                  double ey = spot[1];
                  int px = (int)Math.floor(ex);
                  int py = (int)Math.floor(ey);
                  if (view.contains(px, py)) {
                     int alpha = verticalAlpha(at[1], renderPy);
                     g.pose().pushMatrix();
                     g.pose().translate((float)(ex - px), (float)(ey - py));
                     int extent;
                     if (heads && mob.face() != null) {
                        extent = drawMobHead(g, mob.face(), px, py, outlineFor(category), alpha);
                     } else {
                        drawDot(g, px, py, radius, scaleAlpha(category.color(), alpha));
                        extent = radius;
                     }

                     int hint = heightHint(at[1] - renderPy);
                     if (category != RadarCategory.ITEMS && hint != 0) {
                        drawHeightArrow(g, px, hint > 0 ? py - extent - 3 : py + extent + 3, hint, alpha);
                     }

                     g.pose().popMatrix();
                  }
               }
            }
         }
      }

      boolean showPlayers = radar && VoxyMapSettings.radarShows(RadarCategory.PLAYERS);

      for (Player other : minecraft.level.players()) {
         if (other != player && showPlayers && !VoxyMapSettings.playerHidden(other.getUUID()) && !other.isInvisibleTo(player)) {
            double ox = Mth.lerp((double)renderPartial, other.xo, other.getX());
            double oy = Mth.lerp((double)renderPartial, other.yo, other.getY());
            double oz = Mth.lerp((double)renderPartial, other.zo, other.getZ());
            double[] spot = place(view, ox, oy, oz);
            double ex = spot == null ? Double.NaN : spot[0];
            double ey = spot == null ? Double.NaN : spot[1];
            int px = (int)Math.floor(ex);
            int py = (int)Math.floor(ey);
            if (spot != null && view.contains(px, py)) {
               int alphax = verticalAlpha(oy, renderPy);
               float otherYaw = Mth.rotLerp(renderPartial, other.yHeadRotO, other.getYHeadRot());
               double rawDirX = PlayerViewConeGeometry.directionX(otherYaw);
               double rawDirZ = PlayerViewConeGeometry.directionZ(otherYaw);
               double oDirX = rotatedX(rawDirX, rawDirZ, view.cosA(), view.sinA());
               double oDirY = rotatedZ(rawDirX, rawDirZ, view.cosA(), view.sinA());
               g.pose().pushMatrix();
               g.pose().translate((float)(ex - px), (float)(ey - py));
               drawPlayerMarker(g, minecraft, other, px, py, alphax, heads, oDirX, oDirY);
               int hint = heightHint(oy - renderPy);
               if (hint != 0) {
                  drawHeightArrow(g, px + (heads ? 5 : 4) + 4, py, hint, alphax);
               }

               g.pose().popMatrix();
            }
         }
      }

      String worldId = currentWorldId(minecraft);
      if (worldId != null && VoxyMapSettings.waypointsEnabled()) {
         for (DimensionLinks.Foreign foreign : DimensionLinks.foreignWaypoints(minecraft)) {
            if (WaypointPrefs.shownOn(foreign.original().id(), WaypointDisplay.Surface.MINIMAP)) {
               drawWaypoint(g, minecraft, view, player, foreign.local(), 153);
            }
         }

         for (WaypointManager.Waypoint waypoint : WaypointManager.visibleForWorld(worldId, WaypointDisplay.Surface.MINIMAP)) {
            drawWaypoint(g, minecraft, view, player, waypoint, 255);
         }
      }

      for (LitematicaPlusBridge.Placement placement : VoxyMapSettings.schematicsEnabled() && !projected3D ? LitematicaPlusBridge.placements() : List.<LitematicaPlusBridge.Placement>of()) {
         if (placement.shown()) {
            int color = placement.selected() ? -16718337 : -869283841;
            double x0 = placement.minX();
            double z0 = placement.minZ();
            double x1 = placement.maxX();
            double z1 = placement.maxZ();
            double reach = worldRadius * 1.5;
            if (!(x1 < renderPx - reach) && !(x0 > renderPx + reach) && !(z1 < renderPz - reach) && !(z0 > renderPz + reach)) {
               x0 = Math.max(x0, renderPx - reach);
               x1 = Math.min(x1, renderPx + reach);
               z0 = Math.max(z0, renderPz - reach);
               z1 = Math.min(z1, renderPz + reach);
               drawGridLine(g, player, view, x0, z0, x1, z0, color);
               drawGridLine(g, player, view, x1, z0, x1, z1, color);
               drawGridLine(g, player, view, x1, z1, x0, z1, color);
               drawGridLine(g, player, view, x0, z1, x0, z0, color);
            }
         }
      }

      drawSelf(g, minecraft, view);
   }

   private static void drawSelf(GuiGraphicsExtractor g, Minecraft minecraft, MinimapRenderer.View view) {
      Player player = minecraft.player;
      float selfHeadYaw = Mth.rotLerp(renderPartial, player.yHeadRotO, player.getYHeadRot());
      double selfRawX = PlayerViewConeGeometry.directionX(selfHeadYaw);
      double selfRawZ = PlayerViewConeGeometry.directionZ(selfHeadYaw);
      double selfDirX = rotatedX(selfRawX, selfRawZ, view.cosA(), view.sinA());
      double selfDirY = rotatedZ(selfRawX, selfRawZ, view.cosA(), view.sinA());
      if (VoxyMapSettings.viewCones().self()) {
         drawFacingIndicator(g, view.centerX(), view.centerY(), selfDirX, selfDirY);
      }

      int selfColor = dev.aell.voxymapaddon.client.gui.PlayerHeadPalette.playerAccent(minecraft, minecraft.player.getUUID(), minecraft.player.getName().getString(), true);
      int selfOutline = dev.aell.voxymapaddon.client.gui.PlayerHeadPalette.playerOutline(minecraft, minecraft.player.getUUID(), minecraft.player.getName().getString(), true);
      drawDirectionalArrow(g, view.centerX(), view.centerY(), selfDirX, selfDirY, 5.2F, selfColor, selfOutline);
   }

   private static void drawWaypoint(
      GuiGraphicsExtractor g, Minecraft minecraft, MinimapRenderer.View view, Player player, WaypointManager.Waypoint waypoint, int alpha
   ) {
      double dx = rotatedX(waypoint.x() - renderPx, waypoint.z() - renderPz, view.cosA(), view.sinA()) * view.scale();
      double dz = rotatedZ(waypoint.x() - renderPx, waypoint.z() - renderPz, view.cosA(), view.sinA()) * view.scale();
      double exw = view.centerX() + dx;
      double eyw = view.centerY() + dz;
      boolean seen = true;
      if (projected3D) {
         double[] spot = place(view, waypoint.x(), waypoint.y(), waypoint.z());
         if (spot == null) {
            seen = false;
         } else {
            exw = spot[0];
            eyw = spot[1];
            // off the 3D frame: the edge arrow points the way the marker lies on screen
            dx = exw - view.centerX();
            dz = eyw - view.centerY();
         }
      }
      int px = (int)Math.floor(exw);
      int py = (int)Math.floor(eyw);
      if (seen && view.contains(px, py)) {
         g.pose().pushMatrix();
         g.pose().translate((float)(exw - px), (float)(eyw - py));
         WaypointIcons.drawCentered(g, minecraft.font, px, py, 9, waypoint.color(), waypoint.initial(), alpha);
         g.pose().popMatrix();
      } else {
         drawOffscreenWaypoint(g, view, view.radius() - 9.0, dx, dz, scaleAlpha(0xFF000000 | waypoint.color(), alpha));
      }
   }

   static int heightHint(double dy) {
      if (dy > 3.0) {
         return 1;
      } else {
         return dy < -3.0 ? -1 : 0;
      }
   }

   private static void drawHeightArrow(GuiGraphicsExtractor g, int x, int y, int direction, int alpha) {
      drawChevron(g, x + 1, y + 1, direction, scaleAlpha(-871757294, alpha));
      drawChevron(g, x, y, direction, scaleAlpha(-1, alpha));
   }

   private static void drawChevron(GuiGraphicsExtractor g, int x, int y, int direction, int color) {
      int tipY = direction > 0 ? y - 1 : y;
      int baseY = direction > 0 ? y : y - 1;
      g.fill(x, tipY, x + 1, tipY + 1, color);
      g.fill(x - 1, baseY, x + 2, baseY + 1, color);
   }

   public static int verticalAlpha(double markerY, double playerY) {
      double dy = Math.abs(markerY - playerY);
      if (dy <= 24.0) {
         return 255;
      } else if (dy >= 64.0) {
         return 80;
      } else {
         double t = (dy - 24.0) / 40.0;
         return (int)Math.round(255.0 - t * 175.0);
      }
   }

   static int scaleAlpha(int argb, int alpha) {
      int baseAlpha = argb >>> 24 & 0xFF;
      int scaled = baseAlpha * alpha / 255;
      return scaled << 24 | argb & 16777215;
   }

   static double rotatedX(double dx, double dz, double cosA, double sinA) {
      return dx * cosA - dz * sinA;
   }

   static double rotatedZ(double dx, double dz, double cosA, double sinA) {
      return dx * sinA + dz * cosA;
   }

   private static void drawChunkGrid(GuiGraphicsExtractor g, Player player, MinimapRenderer.View view, double worldRadius) {
      if (VoxyMapSettings.chunkGridEnabled()) {
         double radius = worldRadius * (view.rotated() ? 1.4143 : 1.0) + 2.0;
         double minX = renderPx - radius;
         double maxX = renderPx + radius;
         double minZ = renderPz - radius;
         double maxZ = renderPz + radius;
         int color = 721420287;
         int startGx = (int)(Math.floor(minX / 16.0) * 16.0);

         for (int gx = startGx; gx <= maxX; gx += 16) {
            drawGridLine(g, player, view, gx, minZ, gx, maxZ, color);
         }

         int startGz = (int)(Math.floor(minZ / 16.0) * 16.0);

         for (int gz = startGz; gz <= maxZ; gz += 16) {
            drawGridLine(g, player, view, minX, gz, maxX, gz, color);
         }
      }
   }

   /** Линия маршрута на миникарте: тёмная подложка и цвет способа передвижения, неизвестная местность — пунктиром. */
   /** Markers go through the 3D minimap's Voxy camera instead of the flat top-down mapping. */
   private static boolean projected3D;

   /** Screen spot of a world point on the minimap, or null when the 3D camera cannot see it (behind the camera). */
   private static double[] place(MinimapRenderer.View view, double x, double y, double z) {
      if (!projected3D) {
         double dx = x - renderPx;
         double dz = z - renderPz;
         return new double[]{view.exactX(dx, dz), view.exactY(dx, dz)};
      }
      double[] ndc = WindowMapRenderer.project(WindowMapRenderer.MINIMAP, x, Double.isFinite(y) ? y : renderPy, z);
      return ndc == null ? null : new double[]{view.screenX() + (ndc[0] + 1.0) * 0.5 * view.size(), view.screenY() + (1.0 - ndc[1]) * 0.5 * view.size()};
   }

   /** The route line on the 3D minimap: each point goes through the minimap's Voxy camera. */
   private static void drawRoute3D(GuiGraphicsExtractor g, MinimapRenderer.View view) {
      if (!dev.aell.voxymapaddon.client.nav.Navigator.active()) {
         return;
      }

      List<dev.aell.voxymapaddon.client.nav.Route.Point> line = dev.aell.voxymapaddon.client.nav.Navigator.polyline();
      int n = line.size();
      double[] sx = new double[n];
      double[] sy = new double[n];
      boolean[] ok = new boolean[n];
      for (int i = 0; i < n; i++) {
         dev.aell.voxymapaddon.client.nav.Route.Point p = line.get(i);
         double y = Double.isFinite(p.y()) ? p.y() : renderPy;
         double[] ndc = WindowMapRenderer.project(WindowMapRenderer.MINIMAP, p.x(), y + 0.5, p.z());
         if (ndc != null) {
            ok[i] = true;
            sx[i] = view.screenX() + (ndc[0] + 1.0) * 0.5 * view.size();
            sy[i] = view.screenY() + (1.0 - ndc[1]) * 0.5 * view.size();
         }
      }

      for (int pass = 0; pass < 2; pass++) {
         for (int i = 0; i + 1 < n; i++) {
            if (ok[i] && ok[i + 1]) {
               double[] clipped = view.circle()
                  ? clipToCircle(sx[i], sy[i], sx[i + 1], sy[i + 1], view.centerX(), view.centerY(), view.radius() - 1.0)
                  : clipToSquare(sx[i], sy[i], sx[i + 1], sy[i + 1], view.screenX(), view.screenY(), view.size());
               if (clipped != null) {
                  dev.aell.voxymapaddon.client.nav.Route.Point a = line.get(i);
                  if (pass == 0) {
                     drawThickLine(g, clipped, -1, 2, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_CASING, false);
                  } else {
                     drawThickLine(g, clipped, 0, 1, dev.aell.voxymapaddon.client.nav.RouteHud.color(a), a.unknown());
                  }
               }
            }
         }
      }

      dev.aell.voxymapaddon.client.nav.Navigator.Target target = dev.aell.voxymapaddon.client.nav.Navigator.target();
      if (target != null) {
         double ty = Double.isFinite(target.y()) ? target.y() : (n > 0 && Double.isFinite(line.getLast().y()) ? line.getLast().y() : renderPy);
         double[] ndc = WindowMapRenderer.project(WindowMapRenderer.MINIMAP, target.x(), ty + 0.5, target.z());
         if (ndc != null) {
            int px = (int)Math.round(view.screenX() + (ndc[0] + 1.0) * 0.5 * view.size());
            int py = (int)Math.round(view.screenY() + (1.0 - ndc[1]) * 0.5 * view.size());
            if (view.contains(px, py)) {
               drawDot(g, px, py, 2, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_CASING);
               drawDot(g, px, py, 1, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_WALK);
            }
         }
      }
   }

   private static void drawRoute(GuiGraphicsExtractor g, MinimapRenderer.View view) {
      if (!dev.aell.voxymapaddon.client.nav.Navigator.active()) {
         return;
      }

      List<dev.aell.voxymapaddon.client.nav.Route.Point> line = dev.aell.voxymapaddon.client.nav.Navigator.polyline();
      for (int pass = 0; pass < 2; pass++) {
         for (int i = 0; i + 1 < line.size(); i++) {
            dev.aell.voxymapaddon.client.nav.Route.Point a = line.get(i);
            dev.aell.voxymapaddon.client.nav.Route.Point b = line.get(i + 1);
            double x1 = view.exactX(a.x() - renderPx, a.z() - renderPz);
            double y1 = view.exactY(a.x() - renderPx, a.z() - renderPz);
            double x2 = view.exactX(b.x() - renderPx, b.z() - renderPz);
            double y2 = view.exactY(b.x() - renderPx, b.z() - renderPz);
            double[] clipped = view.circle()
               ? clipToCircle(x1, y1, x2, y2, view.centerX(), view.centerY(), view.radius() - 1.0)
               : clipToSquare(x1, y1, x2, y2, view.screenX(), view.screenY(), view.size());
            if (clipped != null) {
               if (pass == 0) {
                  drawThickLine(g, clipped, -1, 2, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_CASING, false);
               } else {
                  drawThickLine(g, clipped, 0, 1, dev.aell.voxymapaddon.client.nav.RouteHud.color(a), a.unknown());
               }
            }
         }
      }

      dev.aell.voxymapaddon.client.nav.Navigator.Target target = dev.aell.voxymapaddon.client.nav.Navigator.target();
      if (target != null) {
         double dx = target.x() - renderPx;
         double dz = target.z() - renderPz;
         int px = (int)Math.round(view.exactX(dx, dz));
         int py = (int)Math.round(view.exactY(dx, dz));
         if (view.contains(px, py)) {
            drawDot(g, px, py, 2, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_CASING);
            drawDot(g, px, py, 1, dev.aell.voxymapaddon.client.nav.RouteHud.COLOR_WALK);
         }
      }
   }

   /** Линия толщиной от {@code from} до {@code to} (смещения поперёк главной оси), по желанию пунктиром 6 на 4 px. */
   private static void drawThickLine(GuiGraphicsExtractor g, double[] c, int from, int to, int color, boolean dashed) {
      int x1 = (int)Math.round(c[0]);
      int y1 = (int)Math.round(c[1]);
      int x2 = (int)Math.round(c[2]);
      int y2 = (int)Math.round(c[3]);
      boolean flat = Math.abs(x2 - x1) >= Math.abs(y2 - y1);
      double length = Math.hypot(x2 - x1, y2 - y1);
      for (int off = from; off <= to; off++) {
         int ox = flat ? 0 : off;
         int oy = flat ? off : 0;
         if (!dashed || length < 1.0) {
            drawLine(g, x1 + ox, y1 + oy, x2 + ox, y2 + oy, color);
            continue;
         }

         for (double at = 0.0; at < length; at += 10.0) {
            double t0 = at / length;
            double t1 = Math.min(at + 6.0, length) / length;
            drawLine(
               g,
               (int)Math.round(x1 + (x2 - x1) * t0) + ox,
               (int)Math.round(y1 + (y2 - y1) * t0) + oy,
               (int)Math.round(x1 + (x2 - x1) * t1) + ox,
               (int)Math.round(y1 + (y2 - y1) * t1) + oy,
               color
            );
         }
      }
   }

   /** Обрезка отрезка по квадрату миникарты (Лианга-Барски). */
   private static double[] clipToSquare(double x1, double y1, double x2, double y2, double left, double top, double size) {
      double t0 = 0.0;
      double t1 = 1.0;
      double dx = x2 - x1;
      double dy = y2 - y1;
      double[] p = {-dx, dx, -dy, dy};
      double[] q = {x1 - left, left + size - 1.0 - x1, y1 - top, top + size - 1.0 - y1};
      for (int i = 0; i < 4; i++) {
         if (p[i] == 0.0) {
            if (q[i] < 0.0) {
               return null;
            }
         } else {
            double r = q[i] / p[i];
            if (p[i] < 0.0) {
               if (r > t1) {
                  return null;
               }

               t0 = Math.max(t0, r);
            } else {
               if (r < t0) {
                  return null;
               }

               t1 = Math.min(t1, r);
            }
         }
      }

      return new double[]{x1 + t0 * dx, y1 + t0 * dy, x1 + t1 * dx, y1 + t1 * dy};
   }

   private static void drawGridLine(
      GuiGraphicsExtractor g, Player player, MinimapRenderer.View view, double worldX1, double worldZ1, double worldX2, double worldZ2, int color
   ) {
      double dx1 = worldX1 - renderPx;
      double dz1 = worldZ1 - renderPz;
      double dx2 = worldX2 - renderPx;
      double dz2 = worldZ2 - renderPz;
      double x1 = view.centerX() + rotatedX(dx1, dz1, view.cosA(), view.sinA()) * view.scale();
      double y1 = view.centerY() + rotatedZ(dx1, dz1, view.cosA(), view.sinA()) * view.scale();
      double x2 = view.centerX() + rotatedX(dx2, dz2, view.cosA(), view.sinA()) * view.scale();
      double y2 = view.centerY() + rotatedZ(dx2, dz2, view.cosA(), view.sinA()) * view.scale();
      if (view.circle()) {
         double[] clipped = clipToCircle(x1, y1, x2, y2, view.centerX(), view.centerY(), view.radius() - 1.0);
         if (clipped == null) {
            return;
         }

         x1 = clipped[0];
         y1 = clipped[1];
         x2 = clipped[2];
         y2 = clipped[3];
      }

      int ix1 = (int)Math.round(x1);
      int iy1 = (int)Math.round(y1);
      int ix2 = (int)Math.round(x2);
      int iy2 = (int)Math.round(y2);
      if (!view.rotated()) {
         g.fill(Math.min(ix1, ix2), Math.min(iy1, iy2), Math.max(ix1, ix2) + 1, Math.max(iy1, iy2) + 1, color);
      } else {
         drawLine(g, ix1, iy1, ix2, iy2, color);
      }
   }

   static double[] clipToCircle(double x1, double y1, double x2, double y2, double centerX, double centerY, double radius) {
      double dx = x2 - x1;
      double dy = y2 - y1;
      double fx = x1 - centerX;
      double fy = y1 - centerY;
      double a = dx * dx + dy * dy;
      double c = fx * fx + fy * fy - radius * radius;
      if (a < 1.0E-12) {
         return c <= 0.0 ? new double[]{x1, y1, x2, y2} : null;
      } else {
         double b = 2.0 * (fx * dx + fy * dy);
         double discriminant = b * b - 4.0 * a * c;
         if (discriminant < 0.0) {
            return null;
         } else {
            double root = Math.sqrt(discriminant);
            double t0 = Math.max(0.0, (-b - root) / (2.0 * a));
            double t1 = Math.min(1.0, (-b + root) / (2.0 * a));
            return t0 > t1 ? null : new double[]{x1 + dx * t0, y1 + dy * t0, x1 + dx * t1, y1 + dy * t1};
         }
      }
   }

   private static void drawCardinalLetters(GuiGraphicsExtractor g, Minecraft minecraft, MinimapRenderer.View view) {
      double radius = view.radius() - 8.0;
      drawCardinalLetter(g, minecraft, view, 0.0, -radius, "N", dev.aell.voxymapaddon.client.ui.Ui.ACCENT);
      drawCardinalLetter(g, minecraft, view, radius, 0.0, "E", dev.aell.voxymapaddon.client.ui.Ui.TEXT);
      drawCardinalLetter(g, minecraft, view, 0.0, radius, "S", dev.aell.voxymapaddon.client.ui.Ui.TEXT);
      drawCardinalLetter(g, minecraft, view, -radius, 0.0, "W", dev.aell.voxymapaddon.client.ui.Ui.TEXT);
   }

   private static void drawCardinalLetter(
      GuiGraphicsExtractor g, Minecraft minecraft, MinimapRenderer.View view, double baseX, double baseZ, String letter, int color
   ) {
      int x = view.centerX() + (int)Math.round(rotatedX(baseX, baseZ, view.cosA(), view.sinA()));
      int y = view.centerY() + (int)Math.round(rotatedZ(baseX, baseZ, view.cosA(), view.sinA()));
      int textWidth = minecraft.font.width(letter);
      dev.aell.voxymapaddon.client.ui.style.UiStyle st = dev.aell.voxymapaddon.client.ui.style.UiStyles.current();
      if (st.vanilla()) {
         st.text(g, minecraft.font, letter, x - textWidth / 2, y - 4, -1, 1.0F);
      } else {
         g.text(minecraft.font, letter, x - textWidth / 2, y - 4, color);
      }
   }

   public static int outlineFor(RadarCategory category) {
      return switch (category) {
         case HOSTILE, NEUTRAL -> category.color();
         default -> -535817192;
      };
   }

   static int[] iconSize(int width, int height, int max) {
      double scale = Math.min(1.0, (double)max / Math.max(width, height));
      return new int[]{Math.max(1, (int)Math.round(width * scale)), Math.max(1, (int)Math.round(height * scale))};
   }

   public static int drawMobHead(GuiGraphicsExtractor g, MobHeadIcons.Face face, int px, int py, int outlineColor, int alpha) {
      int[] size = iconSize(face.width(), face.height(), 12);
      int x = px - size[0] / 2;
      int y = py - size[1] / 2;
      int textureWidth = face.width() * 2;
      int outline = scaleAlpha(outlineColor, alpha);

      for (int[] offset : OUTLINE_OFFSETS) {
         g.blit(
            GuiPipeline.TEXTURED,
            face.icon(),
            x + offset[0],
            y + offset[1],
            face.width(),
            0.0F,
            size[0],
            size[1],
            face.width(),
            face.height(),
            textureWidth,
            face.height(),
            outline
         );
      }

      g.blit(
         GuiPipeline.TEXTURED,
         face.icon(),
         x,
         y,
         0.0F,
         0.0F,
         size[0],
         size[1],
         face.width(),
         face.height(),
         textureWidth,
         face.height(),
         scaleAlpha(-1, alpha)
      );
      return size[1] / 2 + 1;
   }

   public static void drawPlayerMarker(GuiGraphicsExtractor g, Minecraft minecraft, Player other, int px, int py, int alpha, boolean heads) {
      float yaw = other.getYHeadRot();
      drawPlayerMarker(
         g, minecraft, other, px, py, alpha, heads, PlayerViewConeGeometry.directionX(yaw), PlayerViewConeGeometry.directionZ(yaw)
      );
   }

   public static void drawPlayerMarker(
      GuiGraphicsExtractor g, Minecraft minecraft, Player other, int px, int py, int alpha, boolean heads, double dirX, double dirY
   ) {
      if (VoxyMapSettings.viewCones().others()) {
         drawFacingIndicator(g, px, py, dirX, dirY);
      }

      // другие игроки — только голова с тонкой обводкой цвета их скина, без стрелки
      boolean tabDown = MinimapHeads.isTabDown(minecraft);
      Identifier skin = PlayerHeadIcon.resolveSkinTexture(minecraft, other.getUUID());
      int rawAccent = dev.aell.voxymapaddon.client.gui.PlayerHeadPalette.playerHeadOutline(minecraft, other.getUUID(), other.getName().getString(), false);
      int outColor = scaleAlpha(rawAccent, alpha);
      if (skin != null) {
         g.fill(px - 5, py - 5, px + 5, py + 5, outColor);
         PlayerHeadIcon.draw(g, skin, px - 4, py - 4, 8, scaleAlpha(-1, alpha));
      } else {
         drawDot(g, px, py, 4, outColor);
      }

      if (VoxyMapSettings.playerNamesMode().shown(tabDown, false)) {
         String name = other.getName().getString();
         int nameWidth = minecraft.font.width(name);
         int nameX = px - nameWidth / 2;
         int nameY = py - 6 - 10;
         dev.aell.voxymapaddon.client.ui.style.UiStyle st = dev.aell.voxymapaddon.client.ui.style.UiStyles.current();
         if (st.vanilla()) {
            st.nameplate(g, minecraft.font, name, nameX, nameY, -1, alpha / 255.0F);
         } else {
            g.fill(nameX - 2, nameY - 1, nameX + nameWidth + 2, nameY + 8, scaleAlpha(-1727854316, alpha));
            g.text(minecraft.font, name, nameX, nameY, scaleAlpha(-1, alpha));
         }
      }
   }

   private static DynamicTexture smoothArrowBodyTex;
   private static DynamicTexture smoothArrowShadowTex;
   private static Identifier smoothArrowBodyId;
   private static Identifier smoothArrowShadowId;

   private static void ensureSmoothArrowTextures() {
      if (smoothArrowBodyTex != null && smoothArrowShadowTex != null) {
         return;
      }

      int size = 64;
      NativeImage body = new NativeImage(size, size, true);
      NativeImage shadow = new NativeImage(size, size, true);
      float cx = 32.0F;
      float cy = 32.0F;
      float tipX = 0.0F;
      float tipY = 17.5F;
      float leftX = -13.0F;
      float leftY = -12.5F;
      float rightX = 13.0F;
      float rightY = -12.5F;
      float notchX = 0.0F;
      float notchY = -5.5F;

      for (int py = 0; py < size; py++) {
         for (int px = 0; px < size; px++) {
            float bodySum = 0.0F;
            float shadowSum = 0.0F;
            for (int sy = 0; sy < 4; sy++) {
               for (int sx = 0; sx < 4; sx++) {
                  float x = (px + (sx + 0.5F) * 0.25F) - cx;
                  float y = (py + (sy + 0.5F) * 0.25F) - cy;
                  float d = arrowSignedDistance(x, y, tipX, tipY, leftX, leftY, rightX, rightY, notchX, notchY);
                  if (d <= 0.0F) {
                     bodySum += 1.0F;
                  } else if (d < 1.0F) {
                     bodySum += 1.0F - d;
                  }

                  float ds = d - 2.6F;
                  if (ds <= 0.0F) {
                     shadowSum += 1.0F;
                  } else if (ds < 1.3F) {
                     shadowSum += 1.0F - ds / 1.3F;
                  }
               }
            }

            int ba = Math.round((bodySum / 16.0F) * 255.0F);
            int sa = Math.round((shadowSum / 16.0F) * 255.0F);
            body.setPixelABGR(px, py, ba << 24 | 0x00FFFFFF);
            shadow.setPixelABGR(px, py, sa << 24 | 0x00FFFFFF);
         }
      }

      smoothArrowBodyTex = new DynamicTexture(() -> "VoxyMap player arrow body", body);
      smoothArrowShadowTex = new DynamicTexture(() -> "VoxyMap player arrow shadow", shadow);
      smoothArrowBodyTex.upload();
      smoothArrowShadowTex.upload();
      smoothArrowBodyId = Identifier.fromNamespaceAndPath("voxymapaddon", "player_arrow_body");
      smoothArrowShadowId = Identifier.fromNamespaceAndPath("voxymapaddon", "player_arrow_shadow");
      dev.aell.voxymapaddon.client.compat.DynamicTexture.register(smoothArrowBodyId, smoothArrowBodyTex);
      dev.aell.voxymapaddon.client.compat.DynamicTexture.register(smoothArrowShadowId, smoothArrowShadowTex);
   }

   private static float arrowSignedDistance(
      float px, float py, float tx, float ty, float lx, float ly, float rx, float ry, float nx, float ny
   ) {
      boolean inLeft = pointInTriangle(px, py, tx, ty, lx, ly, nx, ny);
      boolean inRight = pointInTriangle(px, py, tx, ty, nx, ny, rx, ry);
      boolean inside = inLeft || inRight;
      float d1 = distToSegment(px, py, tx, ty, lx, ly);
      float d2 = distToSegment(px, py, lx, ly, nx, ny);
      float d3 = distToSegment(px, py, nx, ny, rx, ry);
      float d4 = distToSegment(px, py, rx, ry, tx, ty);
      float minDist = Math.min(Math.min(d1, d2), Math.min(d3, d4));
      return inside ? -minDist : minDist;
   }

   private static boolean pointInTriangle(float px, float py, float ax, float ay, float bx, float by, float cx, float cy) {
      float d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by);
      float d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy);
      float d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay);
      boolean hasNeg = d1 < 0.0F || d2 < 0.0F || d3 < 0.0F;
      boolean hasPos = d1 > 0.0F || d2 > 0.0F || d3 > 0.0F;
      return !(hasNeg && hasPos);
   }

   private static float distToSegment(float px, float py, float ax, float ay, float bx, float by) {
      float vx = bx - ax;
      float vy = by - ay;
      float wx = px - ax;
      float wy = py - ay;
      float c1 = wx * vx + wy * vy;
      if (c1 <= 0.0F) {
         return (float)Math.hypot(px - ax, py - ay);
      }

      float c2 = vx * vx + vy * vy;
      if (c2 <= c1) {
         return (float)Math.hypot(px - bx, py - by);
      }

      float b = c1 / c2;
      float projX = ax + b * vx;
      float projY = ay + b * vy;
      return (float)Math.hypot(px - projX, py - projY);
   }

   /**
    * Направленная стрелка игрока (смотрит строго туда, куда направлено лицо игрока: dirX, dirY).
    * Отцентрирована по точке вращения (cx, cy) и рисуется со сглаживанием FilterMode.LINEAR.
    */
   public static void drawDirectionalArrow(
      GuiGraphicsExtractor g, float cx, float cy, double dirX, double dirY, float size, int color, int outlineColor
   ) {
      double len = Math.hypot(dirX, dirY);
      if (len < 1.0E-4) {
         dirX = 0.0;
         dirY = -1.0;
      } else {
         dirX /= len;
         dirY /= len;
      }

      ensureSmoothArrowTextures();
      // В текстуре стрелка направлена вниз (+Y, 90 градусов в экранных координатах), центр вращения строго в (32, 32).
      float angle = (float)(Math.atan2(dirY, dirX) - Math.PI / 2.0);
      float scale = (size / 5.2F) * 0.25F;

      g.pose().pushMatrix();
      g.pose().translate(cx, cy);
      g.pose().rotate(angle);
      g.pose().scale(scale, scale);

      int shadow = scaleAlpha(outlineColor, 225);
      g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, smoothArrowShadowId, -32, -32, 0.0F, 0.0F, 64, 64, 64, 64, shadow);
      g.blit(net.minecraft.client.gui.GuiPipeline.TEXTURED, smoothArrowBodyId, -32, -32, 0.0F, 0.0F, 64, 64, 64, 64, color);

      g.pose().popMatrix();
   }

   private static void drawOffscreenWaypoint(GuiGraphicsExtractor g, MinimapRenderer.View view, double edge, double dx, double dz, int color) {
      double distance = Math.hypot(dx, dz);
      if (!(distance < 0.001)) {
         double dirX = dx / distance;
         double dirZ = dz / distance;
         int ex;
         int ey;
         if (view.circle()) {
            ex = view.centerX() + (int)Math.round(dirX * edge);
            ey = view.centerY() + (int)Math.round(dirZ * edge);
         } else {
            MinimapRenderer.SquareEdgePoint point = squareEdgeIntersection(dx, dz, edge);
            ex = view.centerX() + point.x();
            ey = view.centerY() + point.y();
         }

         int tailX = ex + (int)Math.round(dirX * 6.0);
         int tailY = ey + (int)Math.round(dirZ * 6.0);
         drawLine(g, ex, ey, tailX, tailY, color);
         drawDot(g, ex, ey, 3, -301331950);
         drawDot(g, ex, ey, 2, color);
      }
   }

   static MinimapRenderer.SquareEdgePoint squareEdgeIntersection(double dx, double dz, double edgeHalf) {
      double distance = Math.hypot(dx, dz);
      double dirX = dx / distance;
      double dirZ = dz / distance;
      double t = Math.min(dirX == 0.0 ? Double.MAX_VALUE : edgeHalf / Math.abs(dirX), dirZ == 0.0 ? Double.MAX_VALUE : edgeHalf / Math.abs(dirZ));
      return new MinimapRenderer.SquareEdgePoint((int)Math.round(dirX * t), (int)Math.round(dirZ * t), dirX, dirZ);
   }

   public static void drawFacingIndicator(GuiGraphicsExtractor g, int centerX, int centerY, float yawDegrees) {
      drawFacingIndicator(g, centerX, centerY, PlayerViewConeGeometry.directionX(yawDegrees), PlayerViewConeGeometry.directionZ(yawDegrees));
   }

   private static void drawFacingIndicator(GuiGraphicsExtractor g, int centerX, int centerY, double dirX, double dirZ) {
      double halfAngle = Math.toRadians(24.0);
      double cos = Math.cos(halfAngle);
      double sin = Math.sin(halfAngle);
      double leftX = dirX * cos - dirZ * sin;
      double leftZ = dirX * sin + dirZ * cos;
      double rightX = dirX * cos + dirZ * sin;
      double rightZ = -dirX * sin + dirZ * cos;
      double length = 11.0;
      int lx = centerX + (int)Math.round(leftX * length);
      int lz = centerY + (int)Math.round(leftZ * length);
      int rx = centerX + (int)Math.round(rightX * length);
      int rz = centerY + (int)Math.round(rightZ * length);
      drawLine(g, centerX, centerY, lx, lz, -866785281);
      drawLine(g, centerX, centerY, rx, rz, -866785281);
      drawLine(g, lx, lz, rx, rz, -2007635969);
   }

   static void drawLine(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int color) {
      double dx = x2 - x1;
      double dy = y2 - y1;
      double length = Math.hypot(dx, dy);
      if (length < 1.0) {
         g.fill(x1, y1, x1 + 1, y1 + 1, color);
      } else {
         float angle = (float)Math.atan2(dy, dx);
         g.pose().pushMatrix();
         g.pose().translate(x1, y1);
         g.pose().rotate(angle);
         g.fill(0, 0, (int)Math.ceil(length) + 1, 1, color);
         g.pose().popMatrix();
      }
   }

   public static void drawDot(GuiGraphicsExtractor g, int centerX, int centerY, int radius, int color) {
      g.fill(centerX - radius, centerY - radius, centerX + radius + 1, centerY + radius + 1, color);
   }

   public static String currentWorldId(Minecraft minecraft) {
      if (minecraft.level == null) {
         return null;
      } else {
         dev.aell.voxymapaddon.client.bobby.WorldId identifier = dev.aell.voxymapaddon.client.bobby.WorldId.of(minecraft.level);
         return identifier == null ? null : identifier.getWorldId();
      }
   }

   private static enum Refresh {
      FULL_WINDOW,
      MISSING,
      SWEEP;
   }

   record SquareEdgePoint(int x, int y, double dirX, double dirZ) {
   }

   private record TileLook(VoxyMapSettings.MinimapColors colors, Set<MapOverlay> overlays, Long slimeSeed) {
   }

   record View(int screenX, int screenY, int size, int centerX, int centerY, double scale, double cosA, double sinA, boolean circle) {
      double radius() {
         return this.size / 2.0;
      }

      boolean contains(int px, int py) {
         if (this.circle) {
            double dx = px + 0.5 - this.centerX;
            double dy = py + 0.5 - this.centerY;
            double r = this.radius() - 1.0;
            return dx * dx + dy * dy <= r * r;
         } else {
            return px >= this.screenX && px < this.screenX + this.size && py >= this.screenY && py < this.screenY + this.size;
         }
      }

      double exactX(double dx, double dz) {
         return this.centerX + MinimapRenderer.rotatedX(dx, dz, this.cosA, this.sinA) * this.scale;
      }

      double exactY(double dx, double dz) {
         return this.centerY + MinimapRenderer.rotatedZ(dx, dz, this.cosA, this.sinA) * this.scale;
      }

      int screenX(double dx, double dz) {
         return this.centerX + (int)Math.round(MinimapRenderer.rotatedX(dx, dz, this.cosA, this.sinA) * this.scale);
      }

      int screenY(double dx, double dz) {
         return this.centerY + (int)Math.round(MinimapRenderer.rotatedZ(dx, dz, this.cosA, this.sinA) * this.scale);
      }

      boolean rotated() {
         return this.cosA != 1.0 || this.sinA != 0.0;
      }
   }
}
