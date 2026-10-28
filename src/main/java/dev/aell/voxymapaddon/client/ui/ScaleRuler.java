package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Масштабная линейка внизу справа: полоска с засечками и подписью «50 м» / «2 км», в 3D с «≈» (перспектива). */
public final class ScaleRuler {
   private static final int TARGET_PX = 70;

   private ScaleRuler() {
   }

   /** Округление вниз до 1-2-5 × 10^n. */
   static double nice(double value) {
      if (value <= 0.0) {
         return 1.0;
      }

      double pow = Math.pow(10.0, Math.floor(Math.log10(value)));
      double n = value / pow;
      double step = n >= 5.0 ? 5.0 : n >= 2.0 ? 2.0 : 1.0;
      return step * pow;
   }

   /** Подпись длины: до 1000 блоков — метры, дальше — километры. */
   static String label(double blocks, boolean approx) {
      String body = blocks >= 1000.0
         ? Component.translatable("overlay.voxymapaddon.scale.km", trim(blocks / 1000.0)).getString()
         : Component.translatable("overlay.voxymapaddon.scale.m", trim(blocks)).getString();
      return (approx ? "≈ " : "") + body;
   }

   private static String trim(double v) {
      return v == Math.rint(v) ? Long.toString((long)v) : String.format(Locale.ROOT, "%.1f", v);
   }

   /**
    * Рисует линейку с правым краем rightX, нижним краем bottomY. blocksPerPixel — масштаб карты; approx — 3D.
    * Возвращает ширину занятого места (0 — масштаб непригоден).
    */
   public static int draw(GuiGraphicsExtractor g, int rightX, int bottomY, double blocksPerPixel, boolean approx, float alpha) {
      if (!(blocksPerPixel > 0.0) || Double.isInfinite(blocksPerPixel)) {
         return 0;
      }

      double blocks = nice(blocksPerPixel * TARGET_PX);
      int px = Math.max(8, (int)Math.round(blocks / blocksPerPixel));
      UiStyle st = UiStyles.current();
      Font font = Minecraft.getInstance().font;
      String text = label(blocks, approx);
      int width = Math.max(px, font.width(text));
      int left = rightX - width;
      int barLeft = rightX - px;
      int color = Ui.withAlpha(st.color(UiStyle.Role.TEXT), alpha);
      int shade = Ui.withAlpha(0xFF000000, alpha * 0.7F);
      int barY = bottomY - 3;
      // тень на 1 px, поверх светлая полоска с засечками на концах
      g.fill(barLeft - 1, barY - 4, barLeft + 2, barY + 2, shade);
      g.fill(rightX - 2, barY - 4, rightX + 1, barY + 2, shade);
      g.fill(barLeft - 1, barY, rightX + 1, barY + 2, shade);
      g.fill(barLeft, barY - 3, barLeft + 1, barY + 1, color);
      g.fill(rightX - 1, barY - 3, rightX, barY + 1, color);
      g.fill(barLeft, barY, rightX, barY + 1, color);
      int tx = rightX - font.width(text);
      if (!st.vanilla()) {
         // в ванильном дизайне тень даёт сам текст
         st.text(g, font, text, tx + 1, barY - 13, 0xFF000000, alpha * 0.7F);
      }

      st.text(g, font, text, tx, barY - 14, st.color(UiStyle.Role.TEXT), alpha);
      return rightX - left;
   }
}
