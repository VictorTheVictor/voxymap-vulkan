package dev.aell.voxymapaddon.client.ui.style;

import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** Дизайн Aell: наш тёмный пиксельный вид, формы из Shape и цвета из Ui — ровно как рисуют текущие виджеты. */
final class AellStyle implements UiStyle {
   private static final int HANDLE_W = 10;

   @Override
   public int color(Role role) {
      return switch (role) {
         case TEXT -> Ui.TEXT;
         case MUTED -> Ui.TEXT_2;
         case FAINT -> Ui.TEXT_3;
         case DISABLED -> Ui.TEXT_OFF;
         case ACCENT -> Ui.ACCENT;
         case ON -> Ui.ON;
         case CHANGED -> Ui.CHANGED;
         case DANGER -> Ui.DANGER;
      };
   }

   @Override
   public int labelColor(float hover, float active, boolean enabled) {
      return enabled ? Ui.mix(Ui.TEXT_2, Ui.TEXT, Math.max(active, hover)) : Ui.TEXT_OFF;
   }

   @Override
   public void text(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color, float alpha) {
      g.text(font, text, x, y, Ui.withAlpha(color, alpha));
   }

   @Override
   public void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(Ui.PANEL, alpha));
   }

   @Override
   public void panelEdge(GuiGraphicsExtractor g, int x, int y, int h, float alpha) {
      g.fill(x, y, x + 1, y + h, Ui.withAlpha(Ui.PANEL_EDGE, alpha));
   }

   @Override
   public void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(Ui.CHROME, alpha));
   }

   @Override
   public void card(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_CARD, Ui.withAlpha(Ui.PANEL, alpha));
      Shape.stroke(g, x, y, w, h, Ui.R_CARD, 1.0F, Ui.withAlpha(Ui.EDGE, alpha));
   }

   @Override
   public void divider(GuiGraphicsExtractor g, int x, int y, int w, float alpha) {
      g.fill(x, y, x + w, y + 1, Ui.withAlpha(Ui.DIVIDER, alpha * 0.6F));
   }

   @Override
   public void button(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float active, boolean enabled, float alpha) {
      float hv = enabled ? hover : 0.0F;
      card(g, x, y, w, h, alpha);
      Shape.fill(g, x + 2, y + 2, w - 4, h - 4, Ui.R_CTRL,
         Ui.withAlpha(Ui.mix(Ui.withAlpha(Ui.ROW_HOVER, hv), Ui.withAlpha(Ui.MOD.left(), 0.55F), active), alpha));
      if (active > 0.01F) {
         Shape.stroke(g, x + 2, y + 2, w - 4, h - 4, Ui.R_CTRL, 1.0F, Ui.withAlpha(Ui.withAlpha(Ui.MOD.top(), 0.8F * active), alpha));
      }
   }

   @Override
   public void toggle(GuiGraphicsExtractor g, int x, int y, float on, float hover, boolean enabled, float alpha) {
      int color = Ui.mix(Ui.OFF, Ui.ON, on);
      Shape.fill(g, x, y, TOGGLE_W, TOGGLE_H, 6, Ui.withAlpha(Ui.withAlpha(color, 0.5F), alpha));
      Shape.stroke(g, x, y, TOGGLE_W, TOGGLE_H, 6, 1.0F, Ui.withAlpha(color, alpha));
      // бегунок 12×12 по дорожке 28×12
      Shape.fill(g, x + 16.0F * on, y, 12, 12, 6, Ui.withAlpha(0xFFF4F4FA, alpha));
   }

   @Override
   public void segmentedBack(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.fill(g, x, y, w, h, 4, Ui.withAlpha(Ui.ROW_DEEP, alpha));
      Shape.stroke(g, x, y, w, h, 4, 1.0F, Ui.withAlpha(Ui.DIVIDER, alpha));
   }

   @Override
   public void segmentedMark(GuiGraphicsExtractor g, float x, int y, float w, int h, int accent, float alpha) {
      Shape.fill(g, x, y, w, h, 3, Ui.withAlpha(Ui.withAlpha(accent, 0.28F), alpha));
      Shape.stroke(g, x, y, w, h, 3, 1.0F, Ui.withAlpha(Ui.withAlpha(accent, 0.8F), alpha));
   }

   @Override
   public void chip(GuiGraphicsExtractor g, int x, int y, int w, int h, float on, float hover, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_CTRL, Ui.withAlpha(Ui.mix(Ui.ROW_HOVER, Ui.withAlpha(Ui.MOD.left(), 0.6F), on), alpha));
   }

   @Override
   public void field(GuiGraphicsExtractor g, int x, int y, int w, int h, float focus, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_CTRL, Ui.withAlpha(Ui.ROW_DEEP, alpha));
      Shape.stroke(g, x, y, w, h, Ui.R_CTRL, 1.0F, Ui.withAlpha(Ui.mix(Ui.DIVIDER, Ui.ACCENT, focus), alpha));
   }

   @Override
   public int sliderInset() {
      return 9;
   }

   @Override
   public int sliderHandleW() {
      return HANDLE_W;
   }

   @Override
   public void slider(GuiGraphicsExtractor g, int x, int y, int w, int h, float k, float hover, float alpha) {
      int trackX = x + 9;
      int trackW = w - 18;
      int ty = y + h / 2 - 1;
      Shape.fill(g, trackX, ty, trackW, 3, 1, Ui.withAlpha(Ui.ROW_DEEP, alpha));
      int fillW = Math.round(trackW * Math.max(0.0F, Math.min(1.0F, k)));
      if (fillW > 0) {
         Shape.fill(g, trackX, ty, fillW, 3, 1, Ui.withAlpha(Ui.withAlpha(Ui.MOD.top(), 0.5F + 0.4F * hover), alpha));
      }

      int hx = trackX + fillW - 5;
      Shape.fill(g, hx, y + 3, HANDLE_W, h - 6, 4, Ui.withAlpha(Ui.mix(Ui.TEXT_2, Ui.TEXT, hover), alpha));
      Shape.stroke(g, hx, y + 3, HANDLE_W, h - 6, 4, 1.0F, Ui.withAlpha(Ui.MOD.top(), alpha * (0.5F + 0.5F * hover)));
   }

   @Override
   public void rowHover(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float alpha) {
      if (hover > 0.01F) {
         Shape.fill(g, x, y, w, h, Ui.R_ROW, Ui.withAlpha(Ui.ROW_HOVER, alpha * hover));
      }
   }

   @Override
   public void rowSelected(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_ROW, Ui.withAlpha(Ui.SELECT_FILL, alpha));
      Shape.stroke(g, x, y, w, h, Ui.R_ROW, 1.0F, Ui.withAlpha(Ui.SELECT_EDGE, alpha));
   }

   @Override
   public void changedBar(GuiGraphicsExtractor g, int x, int y, int h, float alpha) {
      g.fill(x, y, x + 2, y + h, Ui.withAlpha(Ui.CHANGED, alpha));
   }

   @Override
   public void changedMark(GuiGraphicsExtractor g, int x, int y, float alpha) {
      g.fill(x, y, x + 3, y + 3, Ui.withAlpha(Ui.CHANGED, alpha));
   }

   @Override
   public void tab(GuiGraphicsExtractor g, int x, int y, int w, int h, int pad, float selected, float hover, float alpha) {
      if (hover > 0.01F && selected < 0.5F) {
         Shape.fill(g, x, y + 1, w, h - 2, 3, Ui.withAlpha(Ui.ROW_HOVER, alpha * hover));
      }

      if (selected > 0.01F) {
         g.fill(x + pad - 2, y + h - 2, x + w - pad + 2, y + h, Ui.withAlpha(Ui.ACCENT, alpha * selected));
      }
   }

   @Override
   public void categoryItem(GuiGraphicsExtractor g, int x, int y, int w, int h, float selected, float hover, float alpha) {
      float k = Math.max(selected, hover * 0.6F);
      if (k > 0.01F) {
         Shape.fill(g, x, y, w, h, Ui.R_ROW, Ui.withAlpha(selected > 0.5F ? Ui.ROW_FOCUS : Ui.ROW_HOVER, alpha * k));
      }

      if (selected > 0.01F) {
         g.fill(x, y + 2, x + 2, y + h - 2, Ui.withAlpha(Ui.ACCENT, alpha * selected));
      }
   }

   @Override
   public int scrollbarWidth() {
      return 4;
   }

   @Override
   public void scrollbar(GuiGraphicsExtractor g, int x, int y0, int y1, int thumbY, int thumbH, float alpha) {
      g.fill(x, y0, x + 4, y1, Ui.withAlpha(Ui.TRACK, alpha));
      g.fill(x, thumbY, x + 4, thumbY + thumbH, Ui.withAlpha(Ui.THUMB, alpha));
   }

   @Override
   public int keyCap(GuiGraphicsExtractor g, Font font, String key, int x, int y, float alpha) {
      int w = font.width(key) + 8;
      Shape.fill(g, x, y, w, 14, Ui.R_CTRL, Ui.withAlpha(Ui.ROW_DEEP, alpha));
      Shape.stroke(g, x, y, w, 14, Ui.R_CTRL, 1.0F, Ui.withAlpha(Ui.EDGE, alpha));
      g.text(font, key, x + 4, y + 3, Ui.withAlpha(Ui.TEXT, alpha));
      return w;
   }

   @Override
   public void tooltip(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.fill(g, x, y, w, h, 4, Ui.withAlpha(Ui.CHROME, alpha));
      Shape.stroke(g, x, y, w, h, 4, 1.0F, Ui.withAlpha(Ui.EDGE, alpha));
   }

   @Override
   public void text(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color, float alpha) {
      g.text(font, text, x, y, Ui.withAlpha(color, alpha));
   }

   @Override
   public void markTile(GuiGraphicsExtractor g, float x, int y, float w, int h, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_CTRL, Ui.withAlpha(Ui.withAlpha(Ui.MOD.left(), 0.55F), alpha));
      Shape.stroke(g, x, y, w, h, Ui.R_CTRL, 1.0F, Ui.withAlpha(Ui.withAlpha(Ui.MOD.top(), 0.8F), alpha));
   }

   @Override
   public void highlight(GuiGraphicsExtractor g, int x, int y, int w, int h, float k, float alpha) {
      if (k > 0.01F) {
         Shape.fill(g, x, y, w, h, Ui.R_CARD, Ui.withAlpha(Ui.withAlpha(Ui.MOD.right(), 0.54F * k), alpha));
         Shape.stroke(g, x, y, w, h, Ui.R_CARD, 1.0F, Ui.withAlpha(Ui.withAlpha(Ui.MOD.top(), k), alpha));
      }
   }

   @Override
   public void goldOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.stroke(g, x, y, w, h, Ui.R_CARD, 1.0F, Ui.withAlpha(Ui.GOLD, alpha));
   }

   @Override
   public void miniButton(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float press, boolean idle, float alpha) {
      float k = Math.max(hover, press);
      if (k > 0.01F) {
         Shape.fill(g, x, y, w, h, 3, Ui.withAlpha(Ui.mix(Ui.ROW_HOVER, Ui.withAlpha(Ui.ACCENT, 0.45F), press), alpha * k));
      }
   }

   @Override
   public void statusBack(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, float alpha) {
      Shape.fill(g, x, y, w, h, 4, Ui.withAlpha(Ui.withAlpha(color, 0.12F), alpha));
      Shape.stroke(g, x, y, w, h, 4, 1.0F, Ui.withAlpha(Ui.withAlpha(color, 0.45F), alpha));
   }

   @Override
   public boolean vanilla() {
      return false;
   }

   @Override
   public void click() {
   }

   @Override
   public void bigPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      this.panel(g, x, y, w, h, alpha);
   }

   @Override
   public void headerSeparator(GuiGraphicsExtractor g, int x, int y, int w, float alpha) {
      this.divider(g, x, y, w, alpha);
   }

   @Override
   public void footerSeparator(GuiGraphicsExtractor g, int x, int y, int w, float alpha) {
      this.divider(g, x, y, w, alpha);
   }

   @Override
   public void popup(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      int radius = Math.min(Ui.R_CARD, Math.min(w, h) / 2);
      Shape.fill(g, x, y, w, h, radius, Ui.withAlpha(Ui.PANEL, alpha));
      Shape.stroke(g, x, y, w, h, radius, 1.0F, Ui.withAlpha(Ui.EDGE, alpha));
   }

   @Override
   public void nameplate(GuiGraphicsExtractor g, Font font, String text, int x, int y, int textColor, float alpha) {
      int w = font.width(text);
      g.fill(x - 2, y - 1, x + w + 2, y + 8, Ui.withAlpha(-1727854316, alpha));
      g.text(font, text, x, y, Ui.withAlpha(textColor, alpha));
   }

   @Override
   public void infoBox(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_CARD, Ui.withAlpha(Ui.PANEL, alpha));
      Shape.stroke(g, x, y, w, h, Ui.R_CARD, 1.0F, Ui.withAlpha(Ui.EDGE, alpha));
   }

   @Override
   public void infoLine(GuiGraphicsExtractor g, Font font, Component text, int cx, int y, int color, float alpha) {
      g.centeredText(font, text, cx, y, Ui.withAlpha(color, alpha));
   }

   @Override
   public void minimapBack(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, float alpha) {
      Shape.fill(g, x, y, w, h, Ui.R_CARD, Ui.withAlpha(color, alpha));
   }

   @Override
   public void minimapFrame(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      Shape.stroke(g, x, y, w, h, Ui.R_CARD, 1.0F, Ui.withAlpha(Ui.EDGE, alpha));
   }

   @Override
   public void iconButton(GuiGraphicsExtractor g, int x, int y, int w, int h, Icons icon, float hover, float active, boolean enabled, float alpha) {
      this.button(g, x, y, w, h, hover, active, enabled, alpha);
      icon.draw(g, x + (w - Icons.SIZE) / 2, y + (h - Icons.SIZE) / 2, Ui.withAlpha(this.labelColor(hover, active, enabled), alpha));
   }

   private void label(GuiGraphicsExtractor g, Font font, String label, int x, int y, int w, int h, float hover, float active, boolean enabled, float alpha) {
      this.text(g, font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, this.labelColor(hover, active, enabled), alpha);
   }

   @Override
   public void labelButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hover, boolean enabled, float alpha) {
      this.button(g, x, y, w, h, hover, 0.0F, enabled, alpha);
      this.label(g, font, label, x, y, w, h, hover, 0.0F, enabled, alpha);
   }

   @Override
   public void selectedButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hover, boolean selected, boolean enabled, float alpha) {
      float a = selected ? 1.0F : 0.0F;
      this.button(g, x, y, w, h, hover, a, enabled, alpha);
      this.label(g, font, label, x, y, w, h, hover, a, enabled, alpha);
   }

   @Override
   public void cycleTile(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean on, float hover, boolean enabled, float alpha) {
      float a = on ? 1.0F : 0.0F;
      this.button(g, x, y, w, h, hover, a, enabled, alpha);
      this.label(g, font, label, x, y, w, h, hover, a, enabled, alpha);
   }

   @Override
   public int toggleWidth() {
      return TOGGLE_W;
   }

   @Override
   public int toggleHeight() {
      return TOGGLE_H;
   }

   @Override
   public void toggleControl(GuiGraphicsExtractor g, Font font, int x, int y, float on, float hover, boolean enabled, float alpha) {
      this.toggle(g, x, y, on, hover, enabled, alpha);
   }

   @Override
   public void sliderWithValue(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, float k, float hover, String value, float alpha) {
      this.slider(g, x, y, w, h, k, hover, alpha);
   }
}
