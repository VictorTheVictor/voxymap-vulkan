package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.ui.style.Icons;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Ряд маленьких значков в правой колонке карты (над переключателем 3D/2D): настройки, карты миров сервера, Xaero World Map,
 * горячие клавиши. Свободные кнопки не рисуются и не нажимаются. Подсказка рисуется отдельным вызовом поверх всего.
 */
public final class MapToolbar {
   public enum Button {
      SETTINGS(Icons.GEAR, "overlay.voxymapaddon.settings"),
      WORLDS(Icons.GLOBE, "overlay.voxymapaddon.worlds"),
      XAERO(Icons.MINIMAP, "overlay.voxymapaddon.xaero"),
      HELP(Icons.KEYBOARD, "overlay.voxymapaddon.help"),
      /** Terrain picture from the generated chunks: placeholder, the export itself comes later. */
      PICTURE(Icons.PICTURE, "overlay.voxymapaddon.picture");

      private final Icons icon;
      private final String tipKey;

      private Button(Icons icon, String tipKey) {
         this.icon = icon;
         this.tipKey = tipKey;
      }
   }

   public static final int SIZE = 22;
   private static final int GAP = 4;

   private final Fx fx = new Fx();
   private final int[] bx = new int[Button.values().length];
   private final int[] by = new int[Button.values().length];
   private final boolean[] shown = new boolean[Button.values().length];
   private Button hovered;
   private int tipMouseX;
   private int tipMouseY;

   /** Рисует ряд с левым краем x, верхом y. active — какая кнопка «нажата» (окно открыто). */
   public void render(GuiGraphicsExtractor g, int mx, int my, int x, int y, boolean worlds, boolean xaero, Button active, float alpha) {
      this.fx.frame();
      UiStyle st = UiStyles.current();
      this.hovered = null;
      int cx = x;
      for (Button b : Button.values()) {
         boolean visible = switch (b) {
            case WORLDS -> worlds;
            case XAERO -> xaero;
            default -> true;
         };
         int i = b.ordinal();
         this.shown[i] = visible;
         if (!visible) {
            this.bx[i] = this.by[i] = -1;
            continue;
         }

         this.bx[i] = cx;
         this.by[i] = y;
         boolean over = mx >= cx && mx < cx + SIZE && my >= y && my < y + SIZE;
         if (over) {
            this.hovered = b;
            this.tipMouseX = mx;
            this.tipMouseY = my;
         }

         float hv = st.ease(this.fx, b, over ? 1.0F : 0.0F, Ui.HOVER_MS);
         float act = st.ease(this.fx, "a-" + b, b == active ? 1.0F : 0.0F, Ui.SLIDE_MS);
         if (st.vanilla()) {
            st.iconButton(g, cx, y, SIZE, SIZE, b.icon, hv, act, true, alpha);
         } else {
            st.button(g, cx, y, SIZE, SIZE, hv, act, true, alpha);
            b.icon.draw(g, cx + (SIZE - Icons.SIZE) / 2, y + (SIZE - Icons.SIZE) / 2, Ui.withAlpha(st.labelColor(hv, act, true), alpha));
         }

         cx += SIZE + GAP;
      }
   }

   /** Какая кнопка под курсором (null — никакая). */
   public Button at(double mx, double my) {
      for (Button b : Button.values()) {
         int i = b.ordinal();
         if (this.shown[i] && mx >= this.bx[i] && mx < this.bx[i] + SIZE && my >= this.by[i] && my < this.by[i] + SIZE) {
            return b;
         }
      }

      return null;
   }

   public boolean contains(double mx, double my) {
      return this.at(mx, my) != null;
   }

   public int x(Button b) {
      return this.bx[b.ordinal()];
   }

   public int y(Button b) {
      return this.by[b.ordinal()];
   }

   public boolean shown(Button b) {
      return this.shown[b.ordinal()];
   }

   /** Подсказка наведённой кнопки: рисовать в самом конце кадра, поверх остальных панелей. */
   public void renderTooltip(GuiGraphicsExtractor g, int screenW, int screenH) {
      if (this.hovered == null) {
         return;
      }

      UiStyle st = UiStyles.current();
      Font font = Minecraft.getInstance().font;
      String text = Component.translatable(this.hovered.tipKey).getString();
      // ванильная подсказка: отступ 4 px (3 + рамка) со всех сторон, текст с тенью
      boolean van = st.vanilla();
      int pad = van ? 4 : 5;
      int w = font.width(text) + pad * 2;
      int h = 16;
      int tx = Math.max(4, Math.min(screenW - w - 4, this.tipMouseX - w / 2));
      int ty = Math.min(screenH - h - 4, this.tipMouseY + 16);
      if (van) {
         st.popup(g, tx, ty, w, h, 1.0F);
      } else {
         st.tooltip(g, tx, ty, w, h, 1.0F);
      }

      st.text(g, font, text, tx + pad, ty + 4, st.color(UiStyle.Role.TEXT), 1.0F);
   }
}
