package dev.aell.voxymapaddon.client.ui.style;

import dev.aell.voxymapaddon.client.ui.Ui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;

/** Ванильный дизайн: спрайты виджетов Minecraft, тёмные плоские панели, белый текст с тенью. */
final class VanillaStyle implements UiStyle {
   // В 26.4 эти константы у Screen стали приватными.
   private static final net.minecraft.resources.Identifier INWORLD_HEADER_SEPARATOR = net.minecraft.resources.Identifier.withDefaultNamespace("textures/gui/inworld_header_separator.png");
   private static final net.minecraft.resources.Identifier INWORLD_FOOTER_SEPARATOR = net.minecraft.resources.Identifier.withDefaultNamespace("textures/gui/inworld_footer_separator.png");
   private static final Identifier BUTTON = Identifier.withDefaultNamespace("widget/button");
   private static final Identifier BUTTON_HOVER = Identifier.withDefaultNamespace("widget/button_highlighted");
   private static final Identifier BUTTON_OFF = Identifier.withDefaultNamespace("widget/button_disabled");
   private static final Identifier FIELD = Identifier.withDefaultNamespace("widget/text_field");
   private static final Identifier FIELD_FOCUS = Identifier.withDefaultNamespace("widget/text_field_highlighted");
   private static final Identifier SLIDER = Identifier.withDefaultNamespace("widget/slider");
   private static final Identifier SLIDER_HOVER = Identifier.withDefaultNamespace("widget/slider_highlighted");
   private static final Identifier HANDLE = Identifier.withDefaultNamespace("widget/slider_handle");
   private static final Identifier HANDLE_HOVER = Identifier.withDefaultNamespace("widget/slider_handle_highlighted");
   private static final Identifier SCROLL_BACK = Identifier.withDefaultNamespace("widget/scroller_background");
   private static final Identifier MENU_LIST_BG = Identifier.withDefaultNamespace("textures/gui/inworld_menu_list_background.png");
   private static final Identifier SCROLL = Identifier.withDefaultNamespace("widget/scroller");

   // плотнее, чем у LTS (0x70): сквозь панель не читаются подписи карты
   private static final int PANEL = 0xD0101010;
   private static final int BAR = 0x90000000;
   private static final int CARD = 0xC0000000;
   private static final int ROW_HOVER = 0x23FFFFFF;
   private static final int ROW_SELECTED = 0x40FFFFFF;
   private static final int HANDLE_W = 8;

   private static void sprite(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h, float alpha) {
      if (w > 0 && h > 0) {
         g.blitSprite(GuiPipeline.TEXTURED, id, x, y, w, h, Ui.withAlpha(0xFFFFFFFF, alpha));
      }
   }

   @Override
   public int color(Role role) {
      return switch (role) {
         case TEXT -> 0xFFFFFFFF;
         case MUTED -> 0xFFC6C6C6;
         case FAINT -> 0xFFA0A0A0;
         case DISABLED -> 0xFF707070;
         case ACCENT -> 0xFFFFFF55;
         case ON -> 0xFF55FF55;
         case CHANGED -> 0xFFFFAA00;
         case DANGER -> 0xFFFF5555;
      };
   }

   @Override
   public int labelColor(float hover, float active, boolean enabled) {
      return enabled ? 0xFFFFFFFF : 0xFFA0A0A0;
   }

   @Override
   public void text(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color, float alpha) {
      g.text(font, text, x, y, Ui.withAlpha(color, alpha), true);
   }

   @Override
   public void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(PANEL, alpha));
   }

   @Override
   public void panelEdge(GuiGraphicsExtractor g, int x, int y, int h, float alpha) {
      g.fill(x, y, x + 1, y + h, Ui.withAlpha(0x40FFFFFF, alpha));
   }

   @Override
   public void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(BAR, alpha));
   }

   @Override
   public void card(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(CARD, alpha));
   }

   @Override
   public void divider(GuiGraphicsExtractor g, int x, int y, int w, float alpha) {
      g.fill(x, y, x + w, y + 1, Ui.withAlpha(0xBF000000, alpha));
      g.fill(x, y + 1, x + w, y + 2, Ui.withAlpha(0x33FFFFFF, alpha));
   }

   @Override
   public void button(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float active, boolean enabled, float alpha) {
      sprite(g, !enabled ? BUTTON_OFF : (hover > 0.5F || active > 0.5F ? BUTTON_HOVER : BUTTON), x, y, w, h, alpha);
   }

   @Override
   public void toggle(GuiGraphicsExtractor g, int x, int y, float on, float hover, boolean enabled, float alpha) {
      sprite(g, hover > 0.5F && enabled ? SLIDER_HOVER : SLIDER, x, y, TOGGLE_W, TOGGLE_H, alpha);
      if (on > 0.02F) {
         g.fill(x + 1, y + 1, x + TOGGLE_W - 1, y + TOGGLE_H - 1, Ui.withAlpha(0x6055FF55, alpha * on));
      }

      int hx = x + Math.round((TOGGLE_W - HANDLE_W) * on);
      sprite(g, hover > 0.5F && enabled ? HANDLE_HOVER : HANDLE, hx, y, HANDLE_W, TOGGLE_H, alpha);
   }

   @Override
   public void segmentedBack(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      sprite(g, FIELD, x, y, w, h, alpha);
   }

   @Override
   public void segmentedMark(GuiGraphicsExtractor g, float x, int y, float w, int h, int accent, float alpha) {
      int ix = Math.round(x);
      sprite(g, BUTTON_HOVER, ix, y, Math.round(x + w) - ix, h, alpha);
   }

   @Override
   public void chip(GuiGraphicsExtractor g, int x, int y, int w, int h, float on, float hover, float alpha) {
      sprite(g, on > 0.5F || hover > 0.5F ? BUTTON_HOVER : BUTTON, x, y, w, h, alpha);
   }

   @Override
   public void field(GuiGraphicsExtractor g, int x, int y, int w, int h, float focus, float alpha) {
      sprite(g, focus > 0.5F ? FIELD_FOCUS : FIELD, x, y, w, h, alpha);
   }

   @Override
   public int sliderInset() {
      // дорожка для мыши сужена на полручки: центр ручки идёт ровно за курсором
      return HANDLE_W / 2;
   }

   @Override
   public int sliderHandleW() {
      return HANDLE_W;
   }

   @Override
   public void slider(GuiGraphicsExtractor g, int x, int y, int w, int h, float k, float hover, float alpha) {
      boolean hv = hover > 0.5F;
      sprite(g, hv ? SLIDER_HOVER : SLIDER, x, y, w, h, alpha);
      int hx = x + Math.round((w - HANDLE_W) * Math.max(0.0F, Math.min(1.0F, k)));
      sprite(g, hv ? HANDLE_HOVER : HANDLE, hx, y, HANDLE_W, h, alpha);
   }

   @Override
   public void rowHover(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float alpha) {
      if (hover > 0.01F) {
         g.fill(x, y, x + w, y + h, Ui.withAlpha(ROW_HOVER, alpha * hover));
      }
   }

   @Override
   public void rowSelected(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(ROW_SELECTED, alpha));
      g.outline(x, y, w, h, Ui.withAlpha(0xFFFFFFFF, alpha));
   }

   @Override
   public void changedBar(GuiGraphicsExtractor g, int x, int y, int h, float alpha) {
      g.fill(x, y, x + 2, y + h, Ui.withAlpha(0xFFFFAA00, alpha));
   }

   @Override
   public void changedMark(GuiGraphicsExtractor g, int x, int y, float alpha) {
      g.fill(x, y, x + 3, y + 3, Ui.withAlpha(0xFFFFAA00, alpha));
   }

   @Override
   public void tab(GuiGraphicsExtractor g, int x, int y, int w, int h, int pad, float selected, float hover, float alpha) {
      if (selected > 0.5F) {
         sprite(g, BUTTON_HOVER, x, y, w, h, alpha);
      } else if (hover > 0.01F) {
         g.fill(x, y, x + w, y + h, Ui.withAlpha(ROW_HOVER, alpha * hover));
      }
   }

   @Override
   public void categoryItem(GuiGraphicsExtractor g, int x, int y, int w, int h, float selected, float hover, float alpha) {
      tab(g, x, y, w, h, 0, selected, hover, alpha);
   }

   @Override
   public int scrollbarWidth() {
      return 6;
   }

   @Override
   public void scrollbar(GuiGraphicsExtractor g, int x, int y0, int y1, int thumbY, int thumbH, float alpha) {
      sprite(g, SCROLL_BACK, x, y0, 6, y1 - y0, alpha);
      sprite(g, SCROLL, x, thumbY, 6, thumbH, alpha);
   }

   @Override
   public int keyCap(GuiGraphicsExtractor g, Font font, String key, int x, int y, float alpha) {
      int w = font.width(key) + 8;
      g.fill(x, y, x + w, y + 14, Ui.withAlpha(0xFF000000, alpha));
      g.outline(x, y, w, 14, Ui.withAlpha(0xFF808080, alpha));
      g.text(font, key, x + 4, y + 3, Ui.withAlpha(0xFFFFFFFF, alpha), true);
      return w;
   }

   @Override
   public void tooltip(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.fill(x, y, x + w, y + h, Ui.withAlpha(0xF0100010, alpha));
      g.outline(x, y, w, h, Ui.withAlpha(0xFF5000FF, alpha * 0.6F));
   }

   @Override
   public void text(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color, float alpha) {
      g.text(font, text, x, y, Ui.withAlpha(color, alpha), true);
   }

   @Override
   public void markTile(GuiGraphicsExtractor g, float x, int y, float w, int h, float alpha) {
      int ix = Math.round(x);
      sprite(g, BUTTON_HOVER, ix, y, Math.round(x + w) - ix, h, alpha);
   }

   @Override
   public void highlight(GuiGraphicsExtractor g, int x, int y, int w, int h, float k, float alpha) {
      if (k > 0.01F) {
         g.fill(x, y, x + w, y + h, Ui.withAlpha(0x50FFAA00, alpha * k));
      }
   }

   @Override
   public void goldOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      g.outline(x, y, w, h, Ui.withAlpha(0xFFFFAA00, alpha));
   }

   @Override
   public void miniButton(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float press, boolean idle, float alpha) {
      if (idle || hover > 0.01F || press > 0.01F) {
         sprite(g, hover > 0.5F || press > 0.5F ? BUTTON_HOVER : BUTTON, x, y, w, h, alpha);
      }
   }

   @Override
   public void statusBack(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, float alpha) {
      sprite(g, FIELD, x, y, w, h, alpha);
      g.fill(x + 1, y + 1, x + w - 1, y + h - 1, Ui.withAlpha(Ui.withAlpha(color, 0.18F), alpha));
   }

   @Override
   public boolean vanilla() {
      return true;
   }

   @Override
   public void click() {
      UiSound.click();
   }

   private static void tile(GuiGraphicsExtractor g, Identifier id, int x, int y, int w, int h) {
      if (w > 0 && h > 0) {
         g.blit(GuiPipeline.TEXTURED, id, x, y, 0.0F, 0.0F, w, h, 32, 2);
      }
   }

   @Override
   public void bigPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      if (w > 0 && h > 0) {
         // в игре под этим фоном размытый мир; у нас под ним резкая карта — затемняем, чтобы строки читались
         g.fill(x, y, x + w, y + h, 0xA0000000);
         Screen.extractMenuBackgroundTexture(g, MENU_LIST_BG, x, y, 0.0F, 0.0F, w, h);
      }
   }

   @Override
   public void headerSeparator(GuiGraphicsExtractor g, int x, int y, int w, float alpha) {
      tile(g, INWORLD_HEADER_SEPARATOR, x, y, w, 2);
   }

   @Override
   public void footerSeparator(GuiGraphicsExtractor g, int x, int y, int w, float alpha) {
      tile(g, INWORLD_FOOTER_SEPARATOR, x, y, w, 2);
   }

   @Override
   public void popup(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      // видимая рамка подсказки — на 1 px вокруг отступа 3 px от «текстового» прямоугольника
      int in = TooltipRenderUtil.PADDING_LEFT + 1;
      if (w > in * 2 && h > in * 2) {
         TooltipRenderUtil.extractTooltipBackground(g, x + in, y + in, w - in * 2, h - in * 2, null);
      }
   }

   @Override
   public void nameplate(GuiGraphicsExtractor g, Font font, String text, int x, int y, int textColor, float alpha) {
      int w = font.width(text);
      int bg = Minecraft.getInstance().options.getBackgroundColor(0.25F);
      g.fill(x - 2, y - 1, x + w + 2, y + 8, Ui.withAlpha(bg, alpha));
      g.text(font, text, x, y, Ui.withAlpha(textColor, alpha), false);
   }

   @Override
   public void infoBox(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
   }

   @Override
   public void infoLine(GuiGraphicsExtractor g, Font font, Component text, int cx, int y, int color, float alpha) {
      int w = font.width(text);
      int x = cx - w / 2;
      g.fill(x - 1, y - 1, x + w + 1, y + 9, Ui.withAlpha(0x90505050, alpha));
      g.text(font, text, x, y, Ui.withAlpha(0xFFFFFFFF, alpha), false);
   }

   @Override
   public void minimapBack(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, float alpha) {
      // сначала цвет подложки карты (под прозрачные участки), затем рамка подсказки вокруг
      g.fill(x + 2, y + 2, x + w - 2, y + h - 2, Ui.withAlpha(color, alpha));
      TooltipRenderUtil.extractTooltipBackground(g, x + 2, y + 2, w - 4, h - 4, null);
   }

   @Override
   public void minimapFrame(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
   }

   private void sprite(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, boolean lit, boolean enabled, float alpha) {
      sprite(g, !enabled ? BUTTON_OFF : (hover > 0.5F || lit ? BUTTON_HOVER : BUTTON), x, y, w, h, alpha);
   }

   @Override
   public void iconButton(GuiGraphicsExtractor g, int x, int y, int w, int h, Icons icon, float hover, float active, boolean enabled, float alpha) {
      this.sprite(g, x, y, w, h, hover, active > 0.5F, enabled, alpha);
      icon.draw(g, x + (w - Icons.SIZE) / 2, y + (h - Icons.SIZE) / 2, Ui.withAlpha(enabled ? 0xFFFFFFFF : 0xFFA0A0A0, alpha));
   }

   private static void centerLabel(GuiGraphicsExtractor g, Font font, String label, int x, int y, int w, int h, int color, float alpha) {
      g.text(font, label, x + (w - font.width(label)) / 2, y + (h - 8) / 2, Ui.withAlpha(color, alpha), true);
   }

   @Override
   public void labelButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hover, boolean enabled, float alpha) {
      this.sprite(g, x, y, w, h, hover, false, enabled, alpha);
      centerLabel(g, font, label, x, y, w, h, enabled ? 0xFFFFFFFF : 0xFFA0A0A0, alpha);
   }

   @Override
   public void selectedButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hover, boolean selected, boolean enabled, float alpha) {
      if (selected) {
         sprite(g, BUTTON_OFF, x, y, w, h, alpha);
         centerLabel(g, font, label, x, y, w, h, 0xFFFFFFFF, alpha);
         int tw = font.width(label);
         int ty = y + (h - 8) / 2 + 9;
         g.fill(x + (w - tw) / 2, ty, x + (w + tw) / 2, ty + 1, Ui.withAlpha(0xFFFFFFFF, alpha));
      } else {
         this.labelButton(g, font, x, y, w, h, label, hover, enabled, alpha);
      }
   }

   @Override
   public void cycleTile(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean on, float hover, boolean enabled, float alpha) {
      this.labelButton(g, font, x, y, w, h, label + ": " + UiStyle.onOff(on), hover, enabled, alpha);
   }

   @Override
   public int toggleWidth() {
      return 40;
   }

   @Override
   public int toggleHeight() {
      return 14;
   }

   @Override
   public void toggleControl(GuiGraphicsExtractor g, Font font, int x, int y, float on, float hover, boolean enabled, float alpha) {
      this.labelButton(g, font, x, y, 40, 14, UiStyle.onOff(on > 0.5F), hover, enabled, alpha);
   }

   @Override
   public void sliderWithValue(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, float k, float hover, String value, float alpha) {
      this.slider(g, x, y, w, h, k, hover, alpha);
      centerLabel(g, font, value, x, y, w, h, 0xFFFFFFFF, alpha);
   }
}
