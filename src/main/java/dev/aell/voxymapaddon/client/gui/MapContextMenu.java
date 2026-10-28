package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.MapMarks;
import dev.aell.voxymapaddon.client.ui.MapIcon;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Контекстное меню карты. Обычные строки — 18 точек; строка-плитка (tile) — отдельная карточка 22 точки с золотой
 * обводкой и значком предмета слева (разметка карты для мап-арта).
 */
final class MapContextMenu {
   private static final int ROW_H = 18;
   private static final int TILE_H = 24;
   private static final int ICON_W = 20;
   private static final int HEADER_H = 18;
   private static final int PAD_X = 8;
   private List<MapContextMenu.Item> items = List.of();
   private Component header = Component.empty();
   private boolean open;
   private int x;
   private int y;
   private int w;
   private int h;
   private int highlighted = -1;
   private boolean keyboardHighlight;

   boolean isOpen() {
      return this.open;
   }

   void open(double mouseX, double mouseY, Component header, List<MapContextMenu.Item> items, Font font, int screenWidth, int screenHeight) {
      this.header = header;
      this.items = List.copyOf(items);
      int widest = font.width(header);

      for (MapContextMenu.Item item : this.items) {
         widest = Math.max(widest, font.width(item.label()) + (item.tile() ? ICON_W + 8 : 0));
      }

      this.w = Math.min(screenWidth - 16, widest + 20);
      this.h = HEADER_H + 1 + this.rowTop(this.items.size()) + 4;
      this.x = (int)Math.max(8.0, Math.min(mouseX, (double)(screenWidth - this.w - 8)));
      this.y = (int)Math.max(8.0, Math.min(mouseY, (double)(screenHeight - this.h - 8)));
      this.highlighted = -1;
      this.keyboardHighlight = false;
      this.open = true;
   }

   void close() {
      this.open = false;
      this.items = List.of();
      this.highlighted = -1;
   }

   void render(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
      if (this.open) {
         int hovered = this.rowAt(mouseX, mouseY);
         if (hovered >= 0 || !this.keyboardHighlight) {
            this.highlighted = hovered;
            this.keyboardHighlight = false;
         }

         UiStyle style = UiStyles.current();
         if (style.vanilla()) {
            this.renderVanilla(g, font, style);
            return;
         }

         Shape.fill(g, this.x, this.y, this.w, this.h, Ui.R_CARD, Ui.PANEL);
         Shape.stroke(g, this.x, this.y, this.w, this.h, Ui.R_CARD, 1.0F, Ui.EDGE);
         g.fill(this.x, this.y, this.x + this.w, this.y + HEADER_H, Ui.CHROME);
         g.fill(this.x, this.y + HEADER_H, this.x + this.w, this.y + HEADER_H + 1, Ui.DIVIDER);
         g.text(font, this.header, this.x + PAD_X, this.y + (HEADER_H - 8) / 2, Ui.TEXT_2);

         int bodyY = this.y + HEADER_H + 2;
         for (int i = 0; i < this.items.size(); i++) {
            MapContextMenu.Item item = this.items.get(i);
            int rowY = bodyY + this.rowTop(i);
            if (item.tile()) {
               this.renderTile(g, font, item, rowY, i == this.highlighted, false);
               continue;
            }

            if (i == this.highlighted && item.enabled()) {
               Shape.fill(g, this.x + 2, rowY, this.w - 4, ROW_H, Ui.R_ROW, Ui.ROW_HOVER);
               g.fill(this.x + 2, rowY + 2, this.x + 4, rowY + ROW_H - 2, Ui.ACCENT);
            }

            g.text(font, item.label(), this.x + PAD_X, rowY + (ROW_H - 8) / 2, item.enabled() ? Ui.TEXT : Ui.TEXT_OFF);
         }
      }
   }

   /** Ванильный вид: карточка подсказки, белая заливка строки при наведении, как в ванильных списках. */
   private void renderVanilla(GuiGraphicsExtractor g, Font font, UiStyle style) {
      style.popup(g, this.x, this.y, this.w, this.h, 1.0F);
      g.text(font, this.header, this.x + PAD_X, this.y + (HEADER_H - 8) / 2 + 1, 0xFFFFFF55);
      style.headerSeparator(g, this.x + 4, this.y + HEADER_H, this.w - 8, 1.0F);
      int bodyY = this.y + HEADER_H + 2;
      for (int i = 0; i < this.items.size(); i++) {
         MapContextMenu.Item item = this.items.get(i);
         int rowY = bodyY + this.rowTop(i);
         if (item.tile()) {
            this.renderTile(g, font, item, rowY, i == this.highlighted, true);
            continue;
         }

         boolean hot = i == this.highlighted && item.enabled();
         if (hot) {
            g.fill(this.x + 4, rowY, this.x + this.w - 4, rowY + ROW_H, 0xFFFFFFFF);
         }

         int color = !item.enabled() ? 0xFF707070 : (hot ? 0xFF000000 : 0xFFFFFFFF);
         g.text(font, item.label(), this.x + PAD_X, rowY + (ROW_H - 8) / 2, color, !hot);
      }
   }

   /** Плитка: карточка с золотой (мерцающей) обводкой, значок предмета 16×16 слева, подпись золотом. */
   private void renderTile(GuiGraphicsExtractor g, Font font, MapContextMenu.Item item, int rowY, boolean hot, boolean vanilla) {
      int tx = this.x + 4;
      int ty = rowY + 2;
      int tw = this.w - 8;
      int th = TILE_H - 4;
      if (vanilla) {
         g.fill(tx, ty, tx + tw, ty + th, MapMarks.tint(hot ? 0.40F : 0.22F));
         g.outline(tx, ty, tw, th, MapMarks.tint(1.0F));
      } else {
         Shape.fill(g, tx, ty, tw, th, Ui.R_ROW, MapMarks.tint(hot ? 0.30F : 0.16F));
         Shape.stroke(g, tx, ty, tw, th, Ui.R_ROW, 1.0F, MapMarks.tint(0.95F));
      }

      if (item.icon() != null) {
         MapIcon.draw(g, tx + 2, ty + (th - 16) / 2, 16);
      }

      int color = !item.enabled() ? Ui.TEXT_OFF : hot ? 0xFFFFF4D2 : MapMarks.tint(1.0F);
      g.text(font, item.label(), tx + 2 + ICON_W, ty + (th - 8) / 2, color, vanilla);
   }

   /** Верх строки i от начала тела меню (плитки выше обычных строк). */
   private int rowTop(int index) {
      int top = 0;
      for (int i = 0; i < index && i < this.items.size(); i++) {
         top += this.items.get(i).tile() ? TILE_H : ROW_H;
      }

      return top;
   }

   boolean click(double mouseX, double mouseY) {
      if (!this.open) {
         return false;
      } else {
         int row = this.rowAt(mouseX, mouseY);
         if (row >= 0) {
            this.activate(row);
         } else if (!this.inside(mouseX, mouseY)) {
            this.close();
         }

         return true;
      }
   }

   boolean keyPressed(int key) {
      if (!this.open) {
         return false;
      } else {
         if (key == 41) {
            this.close();
         } else if (key == 81 || key == 43) {
            this.moveHighlight(1);
         } else if (key == 82) {
            this.moveHighlight(-1);
         } else if ((key == 40 || key == 88 || key == 44) && this.highlighted >= 0) {
            this.activate(this.highlighted);
         }

         return true;
      }
   }

   private void moveHighlight(int step) {
      if (!this.items.isEmpty()) {
         int index = this.highlighted;

         for (int tries = 0; tries < this.items.size(); tries++) {
            index = Math.floorMod(index + step, this.items.size());
            if (this.items.get(index).enabled()) {
               this.highlighted = index;
               this.keyboardHighlight = true;
               return;
            }
         }
      }
   }

   private void activate(int row) {
      MapContextMenu.Item item = this.items.get(row);
      if (item.enabled()) {
         UiStyles.current().click();
         this.close();
         item.action().run();
      }
   }

   private int rowAt(double mouseX, double mouseY) {
      if (!this.inside(mouseX, mouseY)) {
         return -1;
      } else {
         int startY = this.y + HEADER_H + 2;
         for (int i = 0; i < this.items.size(); i++) {
            int top = startY + this.rowTop(i);
            if (mouseY >= top && mouseY < top + (this.items.get(i).tile() ? TILE_H : ROW_H)) {
               return i;
            }
         }

         return -1;
      }
   }

   private boolean inside(double mouseX, double mouseY) {
      return mouseX >= this.x && mouseX < this.x + this.w && mouseY >= this.y && mouseY < this.y + this.h;
   }

   record Item(Component label, boolean enabled, Runnable action, boolean tile, net.minecraft.world.item.ItemStack icon) {
      Item(Component label, boolean enabled, Runnable action) {
         this(label, enabled, action, false, null);
      }
   }
}
