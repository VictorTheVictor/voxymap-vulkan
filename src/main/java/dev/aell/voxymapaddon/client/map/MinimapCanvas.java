package dev.aell.voxymapaddon.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import dev.aell.voxymapaddon.client.compat.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Полотно миникарты: каждый блок мозаики занимает zoom×zoom точек (чёткие границы блоков), затем полотно
 * поворачивается и рисуется с линейной выборкой (кадровый буфер масштаба и второй буфер поворота).
 * Дробная часть положения игрока уходит в сдвиг матрицей, поэтому карта едет плавно, а не прыжками по блоку.
 */
final class MinimapCanvas {
   private static final int UNDISCOVERED = 0x80000000;
   private static Identifier id;
   private static int generation;
   private static DynamicTexture texture;
   private static int side;
   private static int lastFloorX = Integer.MIN_VALUE;
   private static int lastFloorZ = Integer.MIN_VALUE;
   private static int lastRadius;
   private static int lastZoom;
   private static int lastAlpha = -1;
   private static int lastOriginX = Integer.MIN_VALUE;
   private static int lastOriginZ = Integer.MIN_VALUE;
   private static boolean stale = true;

   private MinimapCanvas() {
   }

   static void markStale() {
      stale = true;
   }

   private static void ensureTexture(Minecraft minecraft, int wanted) {
      if (texture != null && side == wanted) {
         return;
      }

      if (texture != null) {
         dev.aell.voxymapaddon.client.compat.DynamicTexture.release(id);
      }

      id = Identifier.fromNamespaceAndPath("voxymapaddon", "minimap_canvas_" + generation++);
      texture = new DynamicTexture(() -> "VoxyMap minimap canvas", wanted, wanted, false);
      dev.aell.voxymapaddon.client.compat.DynamicTexture.register(id, texture);
      side = wanted;
      stale = true;
   }

   /**
    * Перерисовывает полотно, если сменились блок игрока, масштаб или содержимое мозаики.
    * radius — полуширина окна в блоках, zoom — точек на блок.
    */
   private static void update(Minecraft minecraft, int[] mosaic, int originX, int originZ, int floorX, int floorZ, int radius, int zoom, int alpha) {
      int wanted = 2 * radius * zoom;
      ensureTexture(minecraft, wanted);
      if (!stale && floorX == lastFloorX && floorZ == lastFloorZ && radius == lastRadius && zoom == lastZoom && alpha == lastAlpha && originX == lastOriginX
         && originZ == lastOriginZ) {
         return;
      }

      NativeImage image = texture.getPixels();
      int[] row = new int[2 * radius];
      for (int bz = 0; bz < 2 * radius; bz++) {
         int mz = floorZ - radius + bz - originZ;
         for (int bx = 0; bx < 2 * radius; bx++) {
            int mx = floorX - radius + bx - originX;
            int argb = mz >= 0 && mz < 528 && mx >= 0 && mx < 528 ? mosaic[mz * 528 + mx] : 0;
            if (argb == 0) {
               argb = UNDISCOVERED;
            } else if (alpha != 255 && argb >>> 24 == 255) {
               argb = alpha << 24 | argb & 0xFFFFFF;
            }

            row[bx] = MinimapRenderer.argbToAbgr(argb);
         }

         for (int dz = 0; dz < zoom; dz++) {
            int y = bz * zoom + dz;
            for (int bx = 0; bx < 2 * radius; bx++) {
               int abgr = row[bx];
               int x = bx * zoom;
               for (int dx = 0; dx < zoom; dx++) {
                  image.setPixelABGR(x + dx, y, abgr);
               }
            }
         }
      }

      texture.upload();
      stale = false;
      lastFloorX = floorX;
      lastFloorZ = floorZ;
      lastRadius = radius;
      lastZoom = zoom;
      lastAlpha = alpha;
      lastOriginX = originX;
      lastOriginZ = originZ;
   }

   /**
    * Рисует полотно в центре карты. rotation — поворот карты (радианы), scale — экранных точек на блок.
    */
   static void draw(
      GuiGraphicsExtractor g, Minecraft minecraft, int[] mosaic, int originX, int originZ, double playerX, double playerZ, int radius, double scale,
      int centerX, int centerY, double rotation, float opacity
   ) {
      int zoom = Math.max(1, (int)Math.round(scale));
      int floorX = (int)Math.floor(playerX);
      int floorZ = (int)Math.floor(playerZ);
      update(minecraft, mosaic, originX, originZ, floorX, floorZ, radius, zoom, Math.round(opacity * 255.0F));
      double shiftX = (playerX - floorX) * scale;
      double shiftZ = (playerZ - floorZ) * scale;
      float texel = (float)(scale / zoom);
      int half = radius * zoom;
      g.pose().pushMatrix();
      g.pose().translate(centerX, centerY);
      if (rotation != 0.0) {
         g.pose().rotate((float)rotation);
      }

      g.pose().translate((float)-shiftX, (float)-shiftZ);
      g.pose().scale(texel, texel);
      g.blit(texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR), -half, -half, half, half, 0.0F, 1.0F, 0.0F, 1.0F);
      g.pose().popMatrix();
   }
}
