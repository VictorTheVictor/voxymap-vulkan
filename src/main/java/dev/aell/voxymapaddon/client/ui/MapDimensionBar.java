package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import dev.aell.voxymapaddon.client.map.MapWorlds;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;

/**
 * Кнопка измерения слева на большой карте: обычный мир, Незер, Энд и другие карты сервера — список по щелчку.
 * «Поверхность / Пещеры» — в колонке справа под 3D/2D ({@link MapModeBar}).
 */
public final class MapDimensionBar {
   public interface Host {
      /** Что показано сейчас (null — текущее измерение игрока). */
      MapWorlds.Entry viewedEntry();

      void viewDimension(MapWorlds.Entry entry);
   }

   private record Hit(int x0, int y0, int x1, int y1, Runnable click) {
      boolean contains(double x, double y) {
         return x >= this.x0 && x < this.x1 && y >= this.y0 && y < this.y1;
      }
   }

   private static final int ROW_H = 22;
   private static final int GAP = 4;
   private static final int DIM_W = 118;
   /** Ширина выпадающего списка не меньше этой. */
   private static final int LIST_MIN_W = 220;
   private static final int ITEM_H = 18;
   private static final int LIST_ROWS = 10;
   private static final float OPEN_ANIM_MS = 190.0F;
   /** Пунктир «показано не то измерение, где игрок» — ярко-красный. */
   private static final int FOREIGN_RED = 0xFFFF3B30;

   private final Host host;
   private final Fx fx = new Fx();
   private UiStyle st = UiStyles.current();
   private final List<Hit> hits = new ArrayList<>();
   private boolean open;
   private float animValue;
   private int scroll;
   private int bx;
   private int by;
   private int bw;
   private int bh;
   /** Выпадающий список: где лежит (для щелчков мимо и колеса). */
   private int lx;
   private int ly;
   private int lw;
   private int lh;

   public MapDimensionBar(Host host) {
      this.host = host;
   }

   private static String t(String key) {
      return Component.translatable(key).getString();
   }

   public boolean isOpen() {
      return this.open;
   }

   public void close() {
      this.open = false;
   }

   public boolean contains(double x, double y) {
      boolean row = x >= this.bx && x < this.bx + this.bw && y >= this.by && y < this.by + this.bh;
      boolean list = this.isVisible() && x >= this.lx && x < this.lx + this.lw && y >= this.ly && y < this.ly + this.lh;
      return row || list;
   }

   /** Щелчок: по строке или списку — съеден; мимо открытого списка — список закрывается (щелчок тоже съеден). */
   public boolean mouseClicked(double x, double y) {
      for (int i = this.hits.size() - 1; i >= 0; i--) {
         Hit hit = this.hits.get(i);
         if (hit.contains(x, y)) {
            hit.click().run();
            this.st.click();
            return true;
         }
      }

      if (this.open) {
         // щелчок по списку, пока он раскрывается, съедается; мимо — закрывает
         if (!(x >= this.lx && x < this.lx + this.lw && y >= this.ly && y < this.ly + this.lh)) {
            this.open = false;
         }

         return true;
      }

      return this.contains(x, y);
   }

   public boolean scrolled(double x, double y, double dy) {
      if (this.open && this.animValue > 0.98F && x >= this.lx && x < this.lx + this.lw && y >= this.ly && y < this.ly + this.lh) {
         int max = Math.max(0, MapWorlds.list().size() - LIST_ROWS);
         this.scroll = Math.max(0, Math.min(max, this.scroll + (dy > 0 ? -1 : 1)));
         return true;
      }

      return false;
   }

   /** Цвета знака измерения: обычный мир — зелёный, Незер — красный, Энд — фиолетовый, остальные — серые. */
   private static Ui.Accent accentOf(Identifier dim) {
      if (dim.equals(Level.OVERWORLD.identifier())) {
         return Ui.GREEN;
      }

      if (dim.equals(Level.NETHER.identifier())) {
         return Ui.RED;
      }

      return dim.equals(Level.END.identifier()) ? Ui.PURPLE : Ui.GRAY;
   }

   /** Знак измерения: квадрат 8×8 с гранями канона (верх светлее, свет слева). */
   private static void glyph(GuiGraphicsExtractor g, int x, int y, Ui.Accent ac, float alpha) {
      g.fill(x, y, x + 8, y + 8, Ui.withAlpha(ac.right(), alpha));
      g.fill(x, y, x + 4, y + 8, Ui.withAlpha(ac.left(), alpha));
      g.fill(x, y, x + 8, y + 2, Ui.withAlpha(ac.top(), alpha));
   }

   private static String ellipsize(Font font, String text, int maxW) {
      if (font.width(text) <= maxW) {
         return text;
      }

      String dots = "…";
      int end = text.length();
      while (end > 0 && font.width(text.substring(0, end) + dots) > maxW) {
         end--;
      }

      return text.substring(0, end) + dots;
   }

   /** Рисует строку с левым краем x от y; возвращает нижнюю границу (без выпадающего списка — он поверх всего). */
   public int render(GuiGraphicsExtractor g, int mx, int my, int x, int y, float alpha) {
      this.fx.frame();
      this.st = UiStyles.current();
      this.hits.clear();
      Font font = Minecraft.getInstance().font;
      MapWorlds.Entry viewed = this.host.viewedEntry();
      MapWorlds.Entry shown = viewed != null ? viewed : MapWorlds.currentEntry();
      Identifier dim = shown != null ? shown.key().dimension()
         : Minecraft.getInstance().level != null ? Minecraft.getInstance().level.dimension().identifier() : Level.OVERWORLD.identifier();
      String label = shown != null ? shown.label() : MapWorlds.dimensionName(dim);
      if (shown != null && !shown.detail().isEmpty()) {
         label = label + " · " + shown.detail();
      }

      this.bx = x;
      this.by = y;
      // кнопка измерения
      boolean over = mx >= x && mx < x + DIM_W && my >= y && my < y + ROW_H;
      float hv = this.st.ease(this.fx, "dim-h", over || this.open ? 1.0F : 0.0F, Ui.HOVER_MS);
      boolean foreign = viewed != null && !viewed.current();
      float fo = this.st.ease(this.fx, "dim-foreign", foreign ? 1.0F : 0.0F, Ui.SLIDE_MS);
      boolean van = this.st.vanilla();
      if (van) {
         // ванильная кнопка (спрайт; подпись и значок рисуем ниже)
         this.st.labelButton(g, font, x, y, DIM_W, ROW_H, "", hv, true, alpha);
      } else {
         this.st.button(g, x, y, DIM_W, ROW_H, hv, 0.0F, true, alpha);
      }

      if (fo > 0.01F) {
         // показано не то измерение, где игрок: жёлтый пунктир по рамке
         dashedOutline(g, x, y, DIM_W, ROW_H, Ui.R_CARD, Ui.withAlpha(FOREIGN_RED, alpha * fo));
      }

      glyph(g, x + 7, y + 7, accentOf(dim), alpha);
      String arrow = van ? (this.open ? "^" : "v") : this.open ? "▴" : "▾";
      int textX = x + 20;
      int textW = DIM_W - 20 - font.width(arrow) - 8;
      this.st.text(g, font, ellipsize(font, label, textW), textX, y + (ROW_H - 8) / 2, this.st.color(UiStyle.Role.TEXT), alpha);
      this.st.text(g, font, arrow, x + DIM_W - font.width(arrow) - 6, y + (ROW_H - 8) / 2, this.st.labelColor(hv, 0.0F, true), alpha);
      this.hits.add(new Hit(x, y, x + DIM_W, y + ROW_H, () -> {
         this.open = !this.open;
         this.scroll = 0;
         if (this.open) {
            MapWorlds.refresh();
         }
      }));
      int right = x + DIM_W;
      this.bw = right - x;
      this.bh = ROW_H;
      return y + ROW_H;
   }

   /** Анимация списка 0..1 (раскрытие вниз). */
   private float anim() {
      if (this.st.vanilla()) {
         // ванильные списки открываются мгновенно
         return this.open ? 1.0F : 0.0F;
      }

      return this.fx.glide("open", this.open ? 1.0F : 0.0F, OPEN_ANIM_MS, 0.0F);
   }

   /** Список ещё виден: открыт или сворачивается. */
   public boolean isVisible() {
      return this.open || this.animValue > 0.0F;
   }

   /** Пунктирный контур 1 px по прямым краям рамки: штрих 3 px, просвет 2 px, углы пропущены. */
   public static void dashedOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
      int step = 5;
      for (int px = x + r; px < x + w - r; px += step) {
         int e = Math.min(px + 3, x + w - r);
         g.fill(px, y, e, y + 1, color);
         g.fill(px, y + h - 1, e, y + h, color);
      }

      for (int py = y + r; py < y + h - r; py += step) {
         int e = Math.min(py + 3, y + h - r);
         g.fill(x, py, x + 1, e, color);
         g.fill(x + w - 1, py, x + w, e, color);
      }
   }

   /** Выпадающий список карт — рисуется последним, поверх остального интерфейса. */
   public void renderList(GuiGraphicsExtractor g, int mx, int my, float alpha) {
      this.animValue = this.anim();
      if (this.animValue <= 0.0F && !this.open) {
         this.lw = this.lh = 0;
         return;
      }

      float a = Math.max(0.0F, Math.min(1.0F, this.animValue));
      float ea = Fx.inOut(a);
      alpha *= ea;
      Font font = Minecraft.getInstance().font;
      List<MapWorlds.Entry> entries = MapWorlds.list();
      int x = this.bx;
      int y = this.by + ROW_H + 2;
      int w = 0;
      for (MapWorlds.Entry e : entries) {
         w = Math.max(w, font.width(this.rowText(e)) + font.width(this.rowNote(e)) + 40);
      }

      w = Math.max(LIST_MIN_W, Math.min(320, w));
      int rows = Math.min(LIST_ROWS, Math.max(1, entries.size()));
      boolean van = this.st.vanilla();
      // у ванильной подсказки рамка с отступом 4 px
      int off = van ? 4 : 3;
      int fullH = rows * ITEM_H + off * 2;
      int h = Math.max(4, Math.round(fullH * ea));
      boolean settled = this.open && a > 0.6F;
      this.lx = x;
      this.ly = y;
      this.lw = w;
      this.lh = h;
      int in = van ? 4 : 0;
      if (van) {
         this.st.popup(g, x, y, w, h, alpha);
      } else {
         this.st.card(g, x, y, w, h, alpha);
      }

      g.enableScissor(x + in, y + in, x + w - in, y + h - in);
      if (entries.isEmpty()) {
         this.st.text(g, font, t("screen.voxymapaddon.dimension.scanning"), x + 8, y + off + (ITEM_H - 8) / 2, this.st.color(UiStyle.Role.MUTED), alpha);
         g.disableScissor();
         return;
      }

      MapWorlds.Entry viewed = this.host.viewedEntry();
      int first = Math.min(this.scroll, Math.max(0, entries.size() - rows));
      int sb = van && entries.size() > rows ? this.st.scrollbarWidth() + 2 : 0;
      int rx = x + (van ? 4 : 2);
      int rw = w - (van ? 8 : 4) - sb;
      for (int i = 0; i < rows && first + i < entries.size(); i++) {
         MapWorlds.Entry e = entries.get(first + i);
         int ry = y + off + i * ITEM_H;
         boolean selected = viewed == null ? e.current() : e.key().equals(viewed.key());
         boolean over = settled && mx >= rx && mx < rx + rw && my >= ry && my < ry + ITEM_H;
         float hv = this.st.ease(this.fx, "row" + e.key(), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (selected) {
            if (van) {
               this.st.rowSelected(g, rx, ry, rw, ITEM_H, alpha);
            } else {
               this.st.chip(g, rx, ry, rw, ITEM_H, 1.0F, 0.0F, alpha);
            }
         } else {
            this.st.rowHover(g, rx, ry, rw, ITEM_H, hv, alpha);
         }

         glyph(g, rx + 6, ry + 5, accentOf(e.key().dimension()), alpha * (e.hasData() ? 1.0F : 0.5F));
         int color = this.st.color(e.hasData() ? UiStyle.Role.TEXT : UiStyle.Role.FAINT);
         this.st.text(g, font, this.rowText(e), rx + 20, ry + (ITEM_H - 8) / 2, color, alpha);
         String note = this.rowNote(e);
         if (!note.isEmpty()) {
            this.st.text(g, font, note, rx + rw - font.width(note) - 6, ry + (ITEM_H - 8) / 2, this.st.color(e.current() ? UiStyle.Role.ACCENT : UiStyle.Role.FAINT), alpha);
         }

         // в начале раскрытия щелчки по строкам не принимаются
         if (settled) {
            MapWorlds.Entry pick = e;
            this.hits.add(new Hit(rx, ry, rx + rw, ry + ITEM_H, () -> {
               this.open = false;
               this.host.viewDimension(pick);
            }));
         }
      }

      if (entries.size() > rows) {
         // полоса прокрутки списка
         int trackH = fullH - off * 2;
         int thumbH = Math.max(8, trackH * rows / entries.size());
         int thumbY = y + off + (trackH - thumbH) * first / Math.max(1, entries.size() - rows);
         if (van) {
            this.st.scrollbar(g, x + w - 4 - this.st.scrollbarWidth(), y + off, y + off + trackH, thumbY, thumbH, alpha);
         } else {
            g.fill(x + w - 3, thumbY, x + w - 2, thumbY + thumbH, Ui.withAlpha(Ui.THUMB, alpha));
         }
      }

      g.disableScissor();
   }

   private String rowText(MapWorlds.Entry e) {
      return e.detail().isEmpty() ? e.label() : e.label() + " · " + e.detail();
   }

   private String rowNote(MapWorlds.Entry e) {
      if (e.current()) {
         return t("screen.voxymapaddon.dimension.here");
      }

      return e.hasData() ? "" : t("screen.voxymapaddon.dimension.no_map");
   }
}
