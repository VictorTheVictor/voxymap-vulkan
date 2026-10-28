package dev.aell.voxymapaddon.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Знаки групп настроек в духе иконок семейства Aell_: изометрические кубики в канонических тройках граней
 * (верх, левая, правая; свет слева). Рисуются построчно, поэтому не зависят от текстур и масштабов.
 */
public final class Glyphs {
   private Glyphs() {
   }

   /** Куб с центром (cx, cy) и «радиусом» s (половина ширины); верхняя грань — ромб 1.732 : 1. */
   public static void cube(GuiGraphicsExtractor g, float cx, float cy, float s, Ui.Accent accent, float alpha) {
      float h = s * 0.5F;
      // вершины шестиугольника: верх, право-верх, право-низ, низ, лево-низ, лево-верх; центр
      float tx = cx;
      float ty = cy - s;
      float rtx = cx + s * 0.866F;
      float rty = cy - h;
      float rbx = cx + s * 0.866F;
      float rby = cy + h;
      float bx = cx;
      float by = cy + s;
      float lbx = cx - s * 0.866F;
      float lby = cy + h;
      float ltx = cx - s * 0.866F;
      float lty = cy - h;
      polygon(g, new float[]{tx, rtx, cx, ltx}, new float[]{ty, rty, cy, lty}, Ui.withAlpha(accent.top(), alpha));
      polygon(g, new float[]{ltx, cx, bx, lbx}, new float[]{lty, cy, by, lby}, Ui.withAlpha(accent.left(), alpha));
      polygon(g, new float[]{cx, rtx, rbx, bx}, new float[]{cy, rty, rby, by}, Ui.withAlpha(accent.right(), alpha));
   }

   /** Знак группы: число и расположение кубиков различают группы и на мелком размере. */
   public static void group(GuiGraphicsExtractor g, int group, float cx, float cy, float s, Ui.Accent accent, float alpha) {
      float u = s * 0.55F;
      switch (group) {
         case 0 -> cube(g, cx, cy, s * 0.92F, accent, alpha);
         case 1 -> {
            cube(g, cx, cy + u * 0.55F, s * 0.62F, accent, alpha);
            cube(g, cx, cy - u * 0.7F, s * 0.62F, accent, alpha);
         }
         case 2 -> {
            cube(g, cx - u * 0.8F, cy + u * 0.45F, s * 0.55F, accent, alpha);
            cube(g, cx + u * 0.8F, cy + u * 0.45F, s * 0.55F, accent, alpha);
            cube(g, cx, cy - u * 0.65F, s * 0.55F, accent, alpha);
         }
         case 3 -> {
            cube(g, cx - u * 0.75F, cy + u * 0.4F, s * 0.6F, accent, alpha);
            cube(g, cx + u * 0.75F, cy - u * 0.2F, s * 0.6F, accent, alpha);
         }
         case 4 -> {
            cube(g, cx - u * 0.6F, cy - u * 0.5F, s * 0.5F, accent, alpha);
            cube(g, cx - u * 0.6F, cy + u * 0.5F, s * 0.5F, accent, alpha);
            cube(g, cx + u * 0.7F, cy + u * 0.5F, s * 0.5F, accent, alpha);
         }
         case 5 -> {
            cube(g, cx, cy - u * 0.9F, s * 0.48F, accent, alpha);
            cube(g, cx - u * 0.85F, cy + u * 0.6F, s * 0.48F, accent, alpha);
            cube(g, cx + u * 0.85F, cy + u * 0.6F, s * 0.48F, accent, alpha);
         }
         case 6 -> {
            cube(g, cx - u * 0.7F, cy - u * 0.4F, s * 0.5F, accent, alpha);
            cube(g, cx + u * 0.7F, cy - u * 0.4F, s * 0.5F, accent, alpha);
            cube(g, cx, cy + u * 0.7F, s * 0.5F, accent, alpha);
         }
         case 7 -> {
            cube(g, cx - u * 0.8F, cy + u * 0.2F, s * 0.55F, accent, alpha);
            cube(g, cx + u * 0.8F, cy - u * 0.2F, s * 0.55F, accent, alpha * 0.55F);
         }
         default -> cube(g, cx, cy, s * 0.8F, accent, alpha * 0.8F);
      }
   }

   /** Заливка выпуклого многоугольника построчно (середина строки внутри). */
   private static void polygon(GuiGraphicsExtractor g, float[] xs, float[] ys, int color) {
      float minY = Float.MAX_VALUE;
      float maxY = -Float.MAX_VALUE;
      for (float v : ys) {
         minY = Math.min(minY, v);
         maxY = Math.max(maxY, v);
      }

      int y0 = (int)Math.floor(minY);
      int y1 = (int)Math.ceil(maxY);
      int n = xs.length;
      for (int y = y0; y < y1; y++) {
         float cy = y + 0.5F;
         float left = Float.MAX_VALUE;
         float right = -Float.MAX_VALUE;
         for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ay = ys[i];
            float by = ys[j];
            if ((ay <= cy && by > cy) || (by <= cy && ay > cy)) {
               float t = (cy - ay) / (by - ay);
               float x = xs[i] + (xs[j] - xs[i]) * t;
               left = Math.min(left, x);
               right = Math.max(right, x);
            }
         }

         if (right > left) {
            int l = (int)Math.round(left);
            int r = (int)Math.round(right);
            if (r > l) {
               g.fill(l, y, r, y + 1, color);
            }
         }
      }
   }
}
