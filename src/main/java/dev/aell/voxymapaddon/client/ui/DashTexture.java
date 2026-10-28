package dev.aell.voxymapaddon.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;

/**
 * Пунктир одним элементом интерфейса: текстура 10×1 (штрих 6, пробел 4) с повтором по u и такая же 1×10 для
 * вертикальных линий. Цвет запечён в текстуры — перекрашиваются, только когда цвет меняется. Тысячи мелких fill на
 * длинных линиях тормозили бы GuiRenderState.
 */
public final class DashTexture {
   private static final int PERIOD = 10;
   private static final int DASH = 6;
   private static DynamicTexture horizontal;
   private static DynamicTexture vertical;
   private static int color;

   private DashTexture() {
   }

   /** Горизонтальный пунктир (x0, y0)–(x1, y1); u в периодах: 0…1 — один штрих с пробелом. */
   public static void blit(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, float u0, float u1, int argb) {
      paint(argb);
      g.blit(horizontal.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST), x0, y0, x1, y1, u0, u1, 0.0F, 1.0F);
   }

   /** Вертикальный пунктир; v в периодах, сверху вниз. */
   public static void blitVertical(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, float v0, float v1, int argb) {
      paint(argb);
      g.blit(vertical.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST), x0, y0, x1, y1, 0.0F, 1.0F, v0, v1);
   }

   private static void paint(int argb) {
      if (horizontal == null) {
         horizontal = new DynamicTexture(() -> "VoxyMap dash", PERIOD, 1, false);
         vertical = new DynamicTexture(() -> "VoxyMap dash vertical", 1, PERIOD, false);
         color = ~argb;
      }

      if (color != argb) {
         int abgr = argb & 0xFF00FF00 | (argb & 0xFF) << 16 | (argb >>> 16) & 0xFF;
         for (int i = 0; i < PERIOD; i++) {
            horizontal.getPixels().setPixelABGR(i, 0, i < DASH ? abgr : 0);
            vertical.getPixels().setPixelABGR(0, i, i < DASH ? abgr : 0);
         }

         horizontal.upload();
         vertical.upload();
         color = argb;
      }
   }
}
