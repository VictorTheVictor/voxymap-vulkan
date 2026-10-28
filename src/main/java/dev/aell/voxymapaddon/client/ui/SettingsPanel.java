package dev.aell.voxymapaddon.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aell.voxymapaddon.client.gui.SettingsCatalog;
import dev.aell.voxymapaddon.client.ui.style.Icons;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;

/**
 * Панель настроек: шапка (поиск, «Сбросить всё», закрыть), слева столбец категорий со значками (на узкой панели — один
 * переключатель категории), справа строки «подпись — сброс — контрол», внизу строка описания наведённой настройки.
 * Изменённая строка: подпись курсивом, полоска слева, кнопка сброса рядом с контролом. Всё рисуется через
 * {@link UiStyle} (Aell или ванильный вид), попадания мышью от вида не зависят. Работает одинаково на отдельном экране
 * и поверх карты; вся логика — в {@link SettingsModel}.
 */
public final class SettingsPanel {
   private static final int HEADER_H = 26;
   private static final int ROW_H = 20;
   private static final int ROW_GAP = 2;
   private static final int SECTION_H = 16;
   private static final int CTRL_H = 16;
   private static final int RESET_W = 14;
   private static final int CAT_H = 20;
   private static final int CAT_STEP = 22;
   private static final int WIDE_MIN = 300;
   private static final long CONFIRM_MS = 3000L;

   private record Hit(int x0, int y0, int x1, int y1, String id, Runnable click, Runnable right, boolean inBody, boolean silent) {
      boolean contains(double x, double y) {
         return x >= this.x0 && x < this.x1 && y >= this.y0 && y < this.y1;
      }
   }

   private record Line(SettingsModel.Setting setting, SettingsModel.Group group) {
   }

   private final Minecraft mc = Minecraft.getInstance();
   private final SettingsModel.Host host;
   private final Fx fx = new Fx();
   private final List<Hit> hits = new ArrayList<>();
   private List<SettingsModel.Group> groups = List.of();
   private UiStyle st = UiStyles.current();
   private int tab;
   private float scrollTarget;
   private float scroll;
   private String search = "";
   private boolean searchFocus;
   private String pressedId;
   private Hit pendingClick;
   private long confirmAt;
   private float alpha = 1.0F;
   private int x;
   private int y;
   private int w;
   private int h;
   private int bodyTop;
   private int bodyBottom;
   private int rowsX;
   private int rowsW;
   private float contentHeight;
   /** Настройка, на которую наведена мышь в этом кадре: её описание — в подвале. */
   private SettingsModel.Setting described;
   private Runnable onClose = () -> {
   };

   public SettingsPanel(SettingsModel.Host host) {
      this.host = host;
      this.refresh();
   }

   public void setOnClose(Runnable onClose) {
      this.onClose = onClose;
   }

   /** Перестроить модель (после смены мира или действия, меняющего набор строк). */
   public void refresh() {
      this.groups = SettingsModel.build(this.host);
      if (this.tab >= this.groups.size()) {
         this.tab = Math.max(0, this.groups.size() - 1);
      }
   }

   public void reopen() {
      SettingsModel.cancelCapture();
      this.scroll = this.scrollTarget = 0.0F;
      this.confirmAt = 0L;
      this.refresh();
   }

   public boolean isSearching() {
      return !this.search.isBlank();
   }

   public boolean searchFocused() {
      return this.searchFocus;
   }

   // ================================================================== помощники

   private static Object k(Object... parts) {
      return java.util.Arrays.asList(parts);
   }

   private Font font() {
      return this.mc.font;
   }

   private String t(String key) {
      return Component.translatable(key).getString();
   }

   private int col(UiStyle.Role role) {
      return this.st.color(role);
   }

   private void text(GuiGraphicsExtractor g, String s, int tx, int ty, int color, float a) {
      this.st.text(g, this.font(), s, tx, ty, color, this.alpha * a);
   }

   private void centered(GuiGraphicsExtractor g, String s, int cx, int ty, int color, float a) {
      this.st.centered(g, this.font(), s, cx, ty, color, this.alpha * a);
   }

   private String fit(String s, int max) {
      Font f = this.font();
      if (max <= 0) {
         return "";
      }

      if (f.width(s) <= max) {
         return s;
      }

      String e = "…";
      int end = s.length();
      while (end > 0 && f.width(s.substring(0, end) + e) > max) {
         end--;
      }

      return end <= 0 ? "" : s.substring(0, end) + e;
   }

   /** Середина текста по вертикали: y + (h − 8) / 2. */
   private int midY(int top, int height) {
      return top + (height - 8) / 2;
   }

   private void hit(int x0, int y0, int x1, int y1, String id, Runnable click, Runnable right, boolean inBody) {
      this.hits.add(new Hit(x0, y0, x1, y1, id, click, right, inBody, false));
   }

   /** Попадание контрола, который может быть недоступен: у недоступного нет ванильного щелчка. */
   private void hit(int x0, int y0, int x1, int y1, String id, Runnable click, Runnable right, boolean inBody, boolean live) {
      this.hits.add(new Hit(x0, y0, x1, y1, id, click, right, inBody, !live));
   }

   /** Значок категории; у «Карт» — заполненная карта из игры (цветная, чуть крупнее маски, по центру места значка). */
   private static void drawGroupIcon(GuiGraphicsExtractor g, SettingsCatalog.Group group, int x, int y, int color) {
      if (group == SettingsCatalog.Group.MAPS) {
         MapIcon.draw(g, x - 2, y - 2, Icons.SIZE + 4);
         return;
      }

      iconOf(group).draw(g, x, y, color);
   }

   /** Значок категории. */
   private static Icons iconOf(SettingsCatalog.Group group) {
      return switch (group) {
         case GENERAL -> Icons.SLIDERS;
         case LAYERS -> Icons.LAYERS;
         case WAYPOINT_LOOK -> Icons.PIN;
         case MINIMAP -> Icons.MINIMAP;
         case INFO -> Icons.INFO;
         case RADAR -> Icons.RADAR;
         case OVERLAYS -> Icons.GRID;
         case MAPS -> Icons.GRID;
         case KEYS -> Icons.KEY;
         case SYNC -> Icons.SYNC;
         case DIAGNOSTICS -> Icons.PULSE;
      };
   }

   private List<Line> lines() {
      List<Line> out = new ArrayList<>();
      if (this.isSearching()) {
         String q = this.search.toLowerCase(Locale.ROOT).trim();
         for (SettingsModel.Group group : this.groups) {
            List<Line> matched = new ArrayList<>();
            for (SettingsModel.Setting s : group.items()) {
               String label = this.t(s.labelKey).toLowerCase(Locale.ROOT);
               String value = s.value != null ? s.value.get().toLowerCase(Locale.ROOT) : "";
               if (label.contains(q) || value.contains(q)) {
                  matched.add(new Line(s, group));
               }
            }

            if (!matched.isEmpty()) {
               out.add(new Line(null, group));
               out.addAll(matched);
            }
         }
      } else if (!this.groups.isEmpty()) {
         SettingsModel.Group group = this.groups.get(this.tab);
         for (SettingsModel.Setting s : group.items()) {
            out.add(new Line(s, group));
         }
      }

      return out;
   }

   // ================================================================== рисование

   /** Рисует панель в прямоугольнике (px, py, pw, ph). alpha — общая прозрачность (появление и затухание). */
   public void render(GuiGraphicsExtractor g, int mouseX, int mouseY, int px, int py, int pw, int ph, float alpha) {
      this.fx.frame();
      this.st = UiStyles.current();
      this.alpha = Math.max(0.0F, Math.min(1.0F, alpha));
      this.x = px;
      this.y = py;
      this.w = pw;
      this.h = ph;
      this.hits.clear();
      this.described = null;
      if (this.alpha <= 0.01F) {
         return;
      }

      // панель без скруглений, кромка 1 px со стороны карты
      if (this.st.vanilla()) {
         this.st.bigPanel(g, px, py, pw, ph, this.alpha);
      } else {
         this.st.panel(g, px, py, pw, ph, this.alpha);
      }

      boolean leftEdge = px > this.mc.getWindow().getGuiScaledWidth() / 2;
      this.st.panelEdge(g, leftEdge ? px : px + pw - 1, py, ph, this.alpha);

      int descLines = ph < 200 ? 1 : ph < 320 ? 2 : 3;
      int footerH = descLines * 10 + 8;
      this.bodyTop = this.drawHeader(g, mouseX, mouseY);
      this.bodyBottom = py + ph - footerH;
      this.drawBody(g, mouseX, mouseY);
      this.drawFooter(g, footerH, descLines);
   }

   /** Шапка: поиск слева, «Сбросить всё» и закрыть справа. Возвращает нижнюю границу. */
   private int drawHeader(GuiGraphicsExtractor g, int mx, int my) {
      Font f = this.font();
      boolean van = this.st.vanilla();
      if (!van) {
         this.st.bar(g, this.x, this.y, this.w, HEADER_H, this.alpha);
      }

      int pad = 8;
      int by = this.y + 4;
      int bh = HEADER_H - 8;
      int right = this.x + this.w - pad;

      // закрыть
      int closeX = right - bh;
      boolean overClose = mx >= closeX && mx < closeX + bh && my >= by && my < by + bh;
      float cv = this.st.ease(this.fx, "close-h", overClose ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (van) {
         this.st.iconButton(g, closeX, by, bh, bh, Icons.CLOSE, cv, 0.0F, true, this.alpha);
      } else {
         this.st.button(g, closeX, by, bh, bh, cv, 0.0F, true, this.alpha);
         Icons.CLOSE.draw(g, closeX + (bh - Icons.SIZE) / 2, by + (bh - Icons.SIZE) / 2, Ui.withAlpha(this.st.labelColor(cv, 0.0F, true), this.alpha));
      }

      this.hit(closeX, by, closeX + bh, by + bh, "close", this.onClose, null, false);
      right = closeX - 4;

      // «Сбросить всё»: значок + подпись, при нехватке места только значок; подтверждение — «Точно? Да · Нет»
      boolean armed = this.confirmAt != 0L && System.currentTimeMillis() - this.confirmAt < CONFIRM_MS;
      if (!armed) {
         this.confirmAt = 0L;
      }

      int total = 0;
      for (SettingsModel.Group group : this.groups) {
         total += SettingsModel.changedCount(group.items());
      }

      int avail = right - (this.x + pad);
      if (armed) {
         String yes = this.t("screen.voxymapaddon.ui.yes");
         String no = this.t("screen.voxymapaddon.ui.no");
         String sure = this.t("screen.voxymapaddon.ui.sure");
         int yesW = f.width(yes) + 12;
         int noW = f.width(no) + 12;
         int noX = right - noW;
         int yesX = noX - 3 - yesW;
         boolean withLabel = avail - 80 >= f.width(sure) + 8 + yesW + noW + 3;
         this.pillButton(g, mx, my, "reset-no", noX, by, noW, bh, no, this.col(UiStyle.Role.TEXT), true);
         this.hit(noX, by, noX + noW, by + bh, "reset-no", () -> this.confirmAt = 0L, null, false);
         this.pillButton(g, mx, my, "reset-yes", yesX, by, yesW, bh, yes, this.col(UiStyle.Role.DANGER), true);
         this.hit(yesX, by, yesX + yesW, by + bh, "reset-yes", () -> {
            SettingsModel.resetAllSettings();
            this.confirmAt = 0L;
            this.refresh();
         }, null, false);
         int used = noW + 3 + yesW;
         if (withLabel) {
            this.text(g, sure, yesX - 4 - f.width(sure), midY(by, bh), this.col(UiStyle.Role.DANGER), 1.0F);
            used += 4 + f.width(sure);
         }

         right -= used + 4;
      } else {
         String label = this.t("screen.voxymapaddon.ui.resetall");
         int full = Icons.SIZE + 4 + f.width(label) + 14;
         boolean withText = avail - full >= 70;
         int rw = withText ? full : bh + 2;
         int rx = right - rw;
         boolean enabled = total > 0;
         boolean over = enabled && mx >= rx && mx < rx + rw && my >= by && my < by + bh;
         float hv = this.st.ease(this.fx, "resetall-h", over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (van) {
            // ванильная кнопка: подпись по центру, при нехватке места — значок
            if (withText) {
               this.st.labelButton(g, f, rx, by, rw, bh, label, hv, enabled, this.alpha);
            } else {
               this.st.iconButton(g, rx, by, rw, bh, Icons.RESET, hv, 0.0F, enabled, this.alpha);
            }
         } else {
            this.st.button(g, rx, by, rw, bh, hv, 0.0F, enabled, this.alpha);
            int color = enabled ? this.col(UiStyle.Role.CHANGED) : this.col(UiStyle.Role.DISABLED);
            int ix = withText ? rx + 7 : rx + (rw - Icons.SIZE) / 2;
            Icons.RESET.draw(g, ix, by + (bh - Icons.SIZE) / 2, Ui.withAlpha(color, this.alpha));
            if (withText) {
               this.text(g, label, ix + Icons.SIZE + 4, midY(by, bh), enabled ? this.st.labelColor(hv, 0.0F, true) : this.col(UiStyle.Role.DISABLED), 1.0F);
            }
         }

         if (enabled) {
            this.hit(rx, by, rx + rw, by + bh, "reset-all", () -> this.confirmAt = System.currentTimeMillis(), null, false);
         }

         right = rx - 4;
      }

      this.drawSearch(g, mx, my, this.x + pad, by, Math.max(40, right - (this.x + pad)), bh);
      int bottom = this.y + HEADER_H;
      if (van) {
         this.st.headerSeparator(g, this.x, bottom, this.w, this.alpha);
         return bottom + 2;
      }

      this.st.divider(g, this.x, bottom, this.w, this.alpha);
      return bottom + 1;
   }

   /** Небольшая подписанная кнопка шапки (подтверждение сброса). */
   private void pillButton(GuiGraphicsExtractor g, int mx, int my, String id, int bx, int by, int bw, int bh, String label, int color, boolean enabled) {
      boolean over = mx >= bx && mx < bx + bw && my >= by && my < by + bh;
      float hv = this.st.ease(this.fx, k("pill", id), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (this.st.vanilla()) {
         this.st.labelButton(g, this.font(), bx, by, bw, bh, "", hv, enabled, this.alpha);
      } else {
         this.st.button(g, bx, by, bw, bh, hv, 0.0F, enabled, this.alpha);
      }

      this.centered(g, label, bx + bw / 2, midY(by, bh), color, 1.0F);
   }

   private void drawSearch(GuiGraphicsExtractor g, int mx, int my, int sx, int sy, int sw, int sh) {
      Font f = this.font();
      float focus = this.st.ease(this.fx, "search-f", this.searchFocus ? 1.0F : 0.0F, Ui.HOVER_MS);
      this.st.field(g, sx, sy, sw, sh, focus, this.alpha);
      Icons.SEARCH.draw(g, sx + 5, sy + (sh - Icons.SIZE) / 2, Ui.withAlpha(this.col(UiStyle.Role.FAINT), this.alpha));
      int textX = sx + 18;
      int room = sw - 22 - (this.search.isEmpty() ? 0 : 12);
      if (this.search.isEmpty() && !this.searchFocus) {
         this.text(g, this.fit(this.t("screen.voxymapaddon.ui.search"), room), textX, midY(sy, sh), this.col(UiStyle.Role.FAINT), 1.0F);
      } else {
         String cut = this.fit(this.search, room);
         this.text(g, cut, textX, midY(sy, sh), this.col(UiStyle.Role.TEXT), 1.0F);
         if (this.searchFocus && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            g.fill(textX + f.width(cut), sy + 3, textX + f.width(cut) + 1, sy + sh - 3, Ui.withAlpha(this.col(this.st.vanilla() ? UiStyle.Role.TEXT : UiStyle.Role.ACCENT), this.alpha));
         }
      }

      if (!this.search.isEmpty()) {
         int bx = sx + sw - 13;
         boolean over = mx >= bx && mx < bx + 12 && my >= sy && my < sy + sh;
         Icons.CLOSE.draw(g, bx + 2, sy + (sh - Icons.SIZE) / 2, Ui.withAlpha(over ? this.col(UiStyle.Role.TEXT) : this.col(UiStyle.Role.MUTED), this.alpha));
         this.hit(bx, sy, bx + 12, sy + sh, "search-clear", () -> {
            this.search = "";
            this.scrollTarget = 0.0F;
         }, null, false);
      }

      this.hit(sx, sy, sx + sw, sy + sh, "search", () -> this.searchFocus = true, null, false);
   }

   // ------------------------------------------------------------------ тело

   private void drawBody(GuiGraphicsExtractor g, int mx, int my) {
      int bodyH = Math.max(0, this.bodyBottom - this.bodyTop);
      int sb = this.st.scrollbarWidth();
      int pad = 6;
      // столбец категорий — если панель достаточно широкая и все пункты помещаются по высоте
      boolean column = this.w >= WIDE_MIN && this.groups.size() * CAT_STEP + 4 <= bodyH;
      int top = this.bodyTop;
      int left = this.x + pad;
      if (column) {
         int colW = Math.min(132, Math.max(96, this.w * 3 / 10));
         this.drawCategoryColumn(g, mx, my, left, top + 4, colW);
         int sepX = left + colW + 3;
         g.fill(sepX, top + 2, sepX + 1, this.bodyBottom - 2, Ui.withAlpha(this.col(UiStyle.Role.FAINT), this.alpha * 0.35F));
         left = sepX + 7;
      } else if (!this.groups.isEmpty()) {
         this.drawCategoryCycler(g, mx, my, left, top + 4, this.x + this.w - pad - left);
         top += 4 + CAT_H + 4;
      }

      this.rowsX = left;
      this.rowsW = this.x + this.w - pad - sb - left;
      int viewH = Math.max(0, this.bodyBottom - top);
      List<Line> lines = this.lines();
      float total = 4.0F;
      for (Line l : lines) {
         total += l.setting() == null ? SECTION_H : ROW_H + ROW_GAP;
      }

      this.contentHeight = total;
      float maxScroll = Math.max(0.0F, total - viewH);
      this.scrollTarget = Math.max(0.0F, Math.min(maxScroll, this.scrollTarget));
      this.scroll = Math.max(0.0F, Math.min(maxScroll, this.st.ease(this.fx, "scroll", this.scrollTarget, 90.0F)));
      if (viewH <= 0) {
         return;
      }

      if (lines.isEmpty()) {
         this.centered(g, this.t("screen.voxymapaddon.ui.nothing"), this.rowsX + this.rowsW / 2, top + 24, this.col(UiStyle.Role.FAINT), 1.0F);
         return;
      }

      int clipTop = top;
      g.enableScissor(this.rowsX - 6, clipTop, this.x + this.w, this.bodyBottom);
      float yy = clipTop - this.scroll + 2;
      for (Line l : lines) {
         if (l.setting() == null) {
            if (yy + SECTION_H >= clipTop && yy <= this.bodyBottom && viewH >= 60) {
               String title = this.t(l.group().titleKey());
               this.text(g, title, this.rowsX, (int)yy + 6, this.col(UiStyle.Role.FAINT), 1.0F);
               int tw = this.font().width(title);
               this.st.divider(g, this.rowsX + tw + 6, (int)yy + 10, Math.max(0, this.rowsW - tw - 6), this.alpha);
            }

            yy += SECTION_H;
         } else {
            if (yy + ROW_H >= clipTop && yy <= this.bodyBottom) {
               this.drawRow(g, mx, my, l.setting(), (int)yy, clipTop);
            }

            yy += ROW_H + ROW_GAP;
         }
      }

      g.disableScissor();
      this.drawScrollbar(g, maxScroll, clipTop, viewH);
   }

   private void drawCategoryColumn(GuiGraphicsExtractor g, int mx, int my, int cx, int cy, int cw) {
      Font f = this.font();
      boolean searching = this.isSearching();
      for (int i = 0; i < this.groups.size(); i++) {
         SettingsModel.Group group = this.groups.get(i);
         int iy = cy + i * CAT_STEP;
         boolean sel = i == this.tab && !searching;
         boolean over = mx >= cx && mx < cx + cw && my >= iy && my < iy + CAT_H;
         float hv = this.st.ease(this.fx, k("cat-h", i), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         float sv = this.st.ease(this.fx, k("cat-s", i), sel ? 1.0F : 0.0F, Ui.HOVER_MS);
         boolean van = this.st.vanilla();
         if (van) {
            // ванильная кнопка-вкладка: выбранная — button_disabled; подпись и значок рисуем сами, слева
            this.st.selectedButton(g, f, cx, iy, cw, CAT_H, "", hv, sel, true, this.alpha);
         } else {
            this.st.categoryItem(g, cx, iy, cw, CAT_H, sv, hv, this.alpha);
         }

         int color = this.st.labelColor(hv, sv, true);
         drawGroupIcon(g, group.id(), cx + 6, iy + (CAT_H - Icons.SIZE) / 2, Ui.withAlpha(color, this.alpha));
         boolean changed = SettingsModel.changedCount(group.items()) > 0;
         int labelW = cw - 6 - Icons.SIZE - 5 - (changed ? 10 : 4);
         String label = this.fit(this.t(group.titleKey()), labelW);
         Component shown = sel ? Component.literal(label).withStyle(ChatFormatting.BOLD) : Component.literal(label);
         this.st.text(g, f, shown, cx + 6 + Icons.SIZE + 5, midY(iy, CAT_H), color, this.alpha);
         if (van && sel) {
            // белая черта под подписью выбранной категории
            int ux = cx + 6 + Icons.SIZE + 5;
            int uy = midY(iy, CAT_H) + 9;
            g.fill(ux, uy, ux + f.width(shown), uy + 1, Ui.withAlpha(0xFFFFFFFF, this.alpha));
         }

         if (changed) {
            this.st.changedMark(g, cx + cw - 7, iy + (CAT_H - 3) / 2, this.alpha);
         }

         int index = i;
         this.hit(cx, iy, cx + cw, iy + CAT_H, "tab" + i, () -> this.selectTab(index), null, false);
      }
   }

   /** Узкая панель: вместо столбца — строка «‹ значок Категория ›». */
   private void drawCategoryCycler(GuiGraphicsExtractor g, int mx, int my, int cx, int cy, int cw) {
      SettingsModel.Group group = this.groups.get(this.tab);
      boolean van = this.st.vanilla();
      if (van) {
         // ванильные кнопки: по краям стрелки, между ними кнопка с названием категории
         this.st.labelButton(g, this.font(), cx + 20, cy, cw - 40, CAT_H, "", 0.0F, true, this.alpha);
      } else {
         this.st.segmentedBack(g, cx, cy, cw, CAT_H, this.alpha);
      }

      int arrow = 20;
      for (int dir = -1; dir <= 1; dir += 2) {
         int ax = dir < 0 ? cx : cx + cw - arrow;
         boolean over = mx >= ax && mx < ax + arrow && my >= cy && my < cy + CAT_H;
         float hv = this.st.ease(this.fx, k("cyc", dir), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (van) {
            this.st.labelButton(g, this.font(), ax, cy, arrow, CAT_H, dir < 0 ? "<" : ">", hv, true, this.alpha);
         } else {
            this.st.miniButton(g, ax + 1, cy + 1, arrow - 2, CAT_H - 2, hv, 0.0F, true, this.alpha);
            this.centered(g, dir < 0 ? "‹" : "›", ax + arrow / 2, midY(cy, CAT_H), this.st.labelColor(hv, 0.0F, true), 1.0F);
         }

         int d = dir;
         this.hit(ax, cy, ax + arrow, cy + CAT_H, "cyc" + dir, () -> this.selectTab((this.tab + this.groups.size() + d) % this.groups.size()), null, false);
      }

      String label = this.fit(this.t(group.titleKey()), cw - arrow * 2 - Icons.SIZE - 12);
      int lw = this.font().width(label) + Icons.SIZE + 5;
      int lx = cx + cw / 2 - lw / 2;
      drawGroupIcon(g, group.id(), lx, cy + (CAT_H - Icons.SIZE) / 2, Ui.withAlpha(this.col(UiStyle.Role.TEXT), this.alpha));
      this.text(g, label, lx + Icons.SIZE + 5, midY(cy, CAT_H), this.col(UiStyle.Role.TEXT), 1.0F);
   }

   private void selectTab(int index) {
      if (index != this.tab || this.isSearching()) {
         this.tab = index;
         this.search = "";
         this.scrollTarget = 0.0F;
      }
   }

   private void drawScrollbar(GuiGraphicsExtractor g, float maxScroll, int top, int viewH) {
      if (maxScroll <= 1.0F) {
         return;
      }

      // целиком в правом поле: появление не двигает строки
      int trackX = this.rowsX + this.rowsW + 2;
      float thumbH = Math.max(16.0F, viewH * viewH / this.contentHeight);
      float thumbY = top + (viewH - thumbH) * (this.scroll / maxScroll);
      this.st.scrollbar(g, trackX, top + 2, this.bodyBottom - 2, (int)thumbY, (int)thumbH, this.alpha);
   }

   private void drawRow(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int ry, int clipTop) {
      Font f = this.font();
      boolean enabled = s.isEnabled();
      boolean changed = SettingsModel.changed(s);
      int left = this.rowsX;
      int right = this.rowsX + this.rowsW;
      boolean inView = my >= clipTop && my < this.bodyBottom;
      boolean over = mx >= left - 6 && mx < right + 4 && my >= ry && my < ry + ROW_H && inView;
      if (over) {
         this.described = s;
      }

      float hv = this.st.ease(this.fx, k("row", s.entry), over && enabled ? 1.0F : 0.0F, Ui.HOVER_MS);
      float a = enabled ? 1.0F : 0.35F;
      this.st.rowHover(g, left - 4, ry, this.rowsW + 8, ROW_H, hv, this.alpha);
      if (changed) {
         this.st.changedBar(g, left - 6, ry, ROW_H, this.alpha);
      }

      int ctrlW = this.controlWidth(s, this.rowsW - RESET_W - 6);
      int ctrlX = right - ctrlW;
      int resetX = ctrlX - 4 - RESET_W;
      int nameRight = (changed ? resetX : ctrlX) - 6;
      String label = this.fit(this.t(s.labelKey), nameRight - left);
      Component name = changed ? Component.literal(label).withStyle(ChatFormatting.ITALIC) : Component.literal(label);
      this.st.text(g, f, name, left, midY(ry, ROW_H), this.col(UiStyle.Role.TEXT), this.alpha * a);
      int cy = ry + (ROW_H - CTRL_H) / 2;
      if (enabled && inView) {
         Runnable click = switch (s.kind) {
            case TOGGLE -> () -> s.flip.run();
            case CHOICE -> () -> s.select.accept((s.selected.getAsInt() + 1) % s.options.get().size());
            case ACTION, TEXT, KEY -> s.action;
            default -> null;
         };
         Runnable rightClick = s.kind == SettingsModel.Kind.CHOICE
            ? () -> s.select.accept((s.selected.getAsInt() + s.options.get().size() - 1) % s.options.get().size())
            : s.rightAction;
         // зона всей строки — самая нижняя: контролы, добавленные позже, получают клики раньше
         this.hit(left - 6, ry, right + 4, ry + ROW_H, "row-" + s.entry, click, rightClick, true);
      }

      switch (s.kind) {
         case TOGGLE -> this.drawToggle(g, mx, my, s, ctrlX, ry, a, enabled);
         case CHOICE -> this.drawChoice(g, mx, my, s, ctrlX, cy, ctrlW, a, enabled);
         case STEPPER -> this.drawStepper(g, mx, my, s, ctrlX, cy, ctrlW, a, enabled);
         case ACTION, TEXT, KEY -> this.drawAction(g, mx, my, s, ctrlX, cy, ctrlW, a, enabled);
         case STATUS -> this.drawStatus(g, s, ctrlX, cy, ctrlW);
      }

      if (changed) {
         this.drawReset(g, mx, my, s, resetX, ry + (ROW_H - RESET_W) / 2);
      }
   }

   private int controlWidth(SettingsModel.Setting s, int room) {
      Font f = this.font();
      int cap = Math.min(150, Math.max(70, (int)(room * 0.62F)));
      int width = switch (s.kind) {
         case TOGGLE -> this.st.vanilla() ? this.st.toggleWidth() : UiStyle.TOGGLE_W + 4 + Math.max(f.width(this.t("screen.voxymapaddon.ui.on")), f.width(this.t("screen.voxymapaddon.ui.off")));
         case CHOICE -> {
            int widest = 0;
            for (String o : s.options.get()) {
               widest = Math.max(widest, f.width(o));
            }

            int count = s.options.get().size();
            int segmented = (widest + 14) * count + 4;
            yield count <= 3 && segmented <= cap ? segmented : Math.min(cap, widest + 40);
         }
         case STEPPER -> Math.min(cap, 96);
         case ACTION, TEXT -> Math.min(cap, Math.max(70, f.width(s.value.get()) + 16));
         // клавиша: в режиме ожидания длинная подсказка занимает почти всю ширину
         case KEY -> SettingsModel.isCapturing(s)
            ? Math.min(Math.max(cap, room - 70), Math.max(70, f.width(s.value.get()) + 16))
            : Math.min(cap, Math.max(70, f.width(s.value.get()) + 16));
         case STATUS -> Math.min(cap, f.width(s.value.get()) + 18);
      };
      return Math.min(width, Math.max(0, room - 40));
   }

   // ------------------------------------------------------------------ контролы

   private void drawToggle(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int cx, int ry, float a, boolean enabled) {
      boolean on = s.on.getAsBoolean();
      float onK = this.st.ease(this.fx, k("tg", s.entry), on ? 1.0F : 0.0F, Ui.TOGGLE_MS);
      String label = this.t("screen.voxymapaddon.ui." + (on ? "on" : "off"));
      boolean van = this.st.vanilla();
      int fullW = van ? this.st.toggleWidth() : UiStyle.TOGGLE_W + 4 + this.font().width(label);
      boolean over = enabled && mx >= cx && mx < cx + fullW && my >= ry && my < ry + ROW_H;
      float hv = this.st.ease(this.fx, k("tgh", s.entry), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (van) {
         // ванильный CycleButton «Вкл»/«Выкл»
         int ty = ry + (ROW_H - this.st.toggleHeight()) / 2;
         this.st.toggleControl(g, this.font(), cx, ty, onK, hv, enabled, this.alpha * a);
      } else {
         int ty = ry + (ROW_H - UiStyle.TOGGLE_H) / 2;
         this.st.toggle(g, cx, ty, onK, hv, enabled, this.alpha * a);
         this.text(g, label, cx + UiStyle.TOGGLE_W + 4, midY(ry, ROW_H), this.col(UiStyle.Role.MUTED), a);
      }

      this.hit(cx, ry, cx + fullW, ry + ROW_H, "tg-" + s.entry, () -> {
         if (enabled) {
            s.flip.run();
         }
      }, null, true, enabled);
   }

   private void drawChoice(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int cx, int cy, int cw, float a, boolean enabled) {
      Font f = this.font();
      List<String> options = s.options.get();
      int count = options.size();
      int sel = Math.max(0, Math.min(count - 1, s.selected.getAsInt()));
      boolean tinted = s.valueColor != null && s.valueColor.getAsInt() != 0;
      int accent = tinted ? s.valueColor.getAsInt() : this.col(UiStyle.Role.ACCENT);
      boolean van = this.st.vanilla();
      if (!van) {
         this.st.segmentedBack(g, cx, cy, cw, CTRL_H, this.alpha * a);
      }

      int widest = 0;
      for (String o : options) {
         widest = Math.max(widest, f.width(o));
      }

      boolean segmented = count <= 3 && (widest + 14) * count + 4 <= cw;
      if (van && segmented) {
         // ванильные кнопки встык: выбранная — button_disabled с белой чертой
         int segW = cw / count;
         for (int i = 0; i < count; i++) {
            int sx = cx + i * segW;
            int sw = i == count - 1 ? cx + cw - sx : segW;
            boolean over = enabled && mx >= sx && mx < sx + sw && my >= cy && my < cy + CTRL_H;
            this.st.selectedButton(g, f, sx, cy, sw, CTRL_H, this.fit(options.get(i), sw - 4), over ? 1.0F : 0.0F, i == sel, enabled, this.alpha * a);
            int index = i;
            this.hit(sx, cy, sx + sw, cy + CTRL_H, "seg-" + s.entry + i, () -> {
               if (enabled) {
                  s.select.accept(index);
               }
            }, null, true, enabled);
         }
      } else if (van) {
         // ванильный CycleButton: одна кнопка с текущим значением, щелчок — дальше, правый — назад
         boolean over = enabled && mx >= cx && mx < cx + cw && my >= cy && my < cy + CTRL_H;
         float hv = this.st.ease(this.fx, k("arr", s.entry, 0), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         String shown = this.fit(options.get(sel), cw - 8);
         if (tinted) {
            this.st.labelButton(g, f, cx, cy, cw, CTRL_H, "", hv, enabled, this.alpha * a);
            this.centered(g, shown, cx + cw / 2, midY(cy, CTRL_H), accent, a);
         } else {
            this.st.labelButton(g, f, cx, cy, cw, CTRL_H, shown, hv, enabled, this.alpha * a);
         }

         this.hit(cx, cy, cx + cw, cy + CTRL_H, "arr-" + s.entry + "0", () -> {
            if (enabled) {
               s.select.accept((s.selected.getAsInt() + 1) % count);
            }
         }, () -> {
            if (enabled) {
               s.select.accept((s.selected.getAsInt() + count - 1) % count);
            }
         }, true, enabled);
      } else if (segmented) {
         float segW = (cw - 4) / (float)count;
         float hx = this.st.spring(this.fx, k("seg", s.entry), cx + 2 + sel * segW, 300.0F, 0.75F);
         this.st.segmentedMark(g, hx, cy + 2, segW, CTRL_H - 4, accent, this.alpha * a);
         for (int i = 0; i < count; i++) {
            int sx = (int)(cx + 2 + i * segW);
            boolean over = mx >= sx && mx < sx + segW && my >= cy && my < cy + CTRL_H;
            float hv = this.st.ease(this.fx, k("segh", s.entry, i), over && i != sel ? 1.0F : 0.0F, Ui.HOVER_MS);
            this.centered(g, this.fit(options.get(i), (int)segW - 4), (int)(sx + segW / 2), midY(cy, CTRL_H), this.st.labelColor(hv, i == sel ? 1.0F : 0.0F, true), a);
            int index = i;
            this.hit(sx, cy, (int)(sx + segW), cy + CTRL_H, "seg-" + s.entry + i, () -> {
               if (enabled) {
                  s.select.accept(index);
               }
            }, null, true, enabled);
         }
      } else {
         int arrow = 14;
         this.centered(g, this.fit(options.get(sel), cw - arrow * 2 - 4), cx + cw / 2, midY(cy, CTRL_H), tinted ? accent : this.col(UiStyle.Role.TEXT), a);
         this.arrow(g, mx, my, s, cx, cy, arrow, -1, count, a, enabled);
         this.arrow(g, mx, my, s, cx + cw - arrow, cy, arrow, 1, count, a, enabled);
      }
   }

   private void arrow(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int ax, int ay, int aw, int dir, int count, float a, boolean enabled) {
      boolean over = mx >= ax && mx < ax + aw && my >= ay && my < ay + CTRL_H;
      float hv = this.st.ease(this.fx, k("arr", s.entry, dir), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      this.st.miniButton(g, ax + 1, ay + 1, aw - 2, CTRL_H - 2, hv, 0.0F, true, this.alpha * a);
      this.centered(g, dir < 0 ? "‹" : "›", ax + aw / 2, midY(ay, CTRL_H), this.st.labelColor(hv, 0.0F, true), a);
      this.hit(ax, ay, ax + aw, ay + CTRL_H, "arr-" + s.entry + dir, () -> {
         if (enabled) {
            s.select.accept((s.selected.getAsInt() + count + dir) % count);
         }
      }, null, true, enabled);
   }

   private void drawStepper(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int cx, int cy, int cw, float a, boolean enabled) {
      // ванильный вид: поле со значением, по краям кнопки − и +
      if (this.st.vanilla()) {
         this.st.field(g, cx + 14, cy, cw - 28, CTRL_H, 0.0F, this.alpha * a);
      } else {
         this.st.segmentedBack(g, cx, cy, cw, CTRL_H, this.alpha * a);
      }

      this.stepButton(g, mx, my, s, "m", cx, cy, "−", s.minus, a, enabled);
      this.stepButton(g, mx, my, s, "p", cx + cw - 14, cy, "+", s.plus, a, enabled);
      this.centered(g, this.fit(s.value.get(), cw - 32), cx + cw / 2, midY(cy, CTRL_H), this.col(UiStyle.Role.TEXT), a);
   }

   private void stepButton(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, String id, int bx, int by, String glyph, Runnable action, float a, boolean enabled) {
      boolean over = mx >= bx && mx < bx + 14 && my >= by && my < by + CTRL_H;
      String hitId = id + "-" + s.entry;
      float hv = this.st.ease(this.fx, k("st", s.entry, id), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      float press = this.st.ease(this.fx, k("stp", s.entry, id), hitId.equals(this.pressedId) ? 1.0F : 0.0F, 90.0F);
      if (this.st.vanilla()) {
         this.st.labelButton(g, this.font(), bx, by, 14, CTRL_H, glyph, over && enabled ? 1.0F : 0.0F, enabled, this.alpha * a);
      } else {
         this.st.miniButton(g, bx + 1, by + 1, 12, CTRL_H - 2, hv, press, true, this.alpha * a);
         this.centered(g, glyph, bx + 7, midY(by, CTRL_H), this.col(UiStyle.Role.TEXT), a);
      }

      this.hit(bx, by, bx + 14, by + CTRL_H, hitId, () -> {
         if (enabled) {
            action.run();
         }
      }, null, true, enabled);
   }

   private void drawAction(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int cx, int cy, int cw, float a, boolean enabled) {
      boolean over = mx >= cx && mx < cx + cw && my >= cy && my < cy + CTRL_H;
      float hv = this.st.ease(this.fx, k("act", s.entry), over && enabled ? 1.0F : 0.0F, Ui.HOVER_MS);
      boolean press = ("btn-" + s.entry).equals(this.pressedId);
      boolean van = this.st.vanilla();
      boolean tinted = s.valueColor != null && s.valueColor.getAsInt() != 0;
      if (van) {
         this.st.labelButton(g, this.font(), cx, cy, cw, CTRL_H, "", hv, enabled, this.alpha * a);
      } else {
         this.st.segmentedBack(g, cx, cy, cw, CTRL_H, this.alpha * a);
         this.st.miniButton(g, cx + 1, cy + 1, cw - 2, CTRL_H - 2, hv, 0.0F, true, this.alpha * a);
      }

      int base = tinted ? s.valueColor.getAsInt() : this.col(van ? UiStyle.Role.TEXT : UiStyle.Role.ACCENT);
      if (SettingsModel.isCapturing(s)) {
         if (van) {
            // как у ванильной кнопки клавиши: жёлтая подпись, пока ждём
            base = this.col(UiStyle.Role.ACCENT);
         } else {
            // ждём клавишу: золотистая рамка
            this.st.goldOutline(g, cx, cy, cw, CTRL_H, this.alpha * a);
         }
      }

      int color = press && !van ? Ui.darken(base, 0.15F) : base;
      this.centered(g, this.fit(s.value.get(), cw - 8), cx + cw / 2, midY(cy, CTRL_H), color, a);
      this.hit(cx, cy, cx + cw, cy + CTRL_H, "btn-" + s.entry, () -> {
         if (enabled && s.action != null) {
            s.action.run();
         }
      }, s.rightAction, true, enabled);
   }

   private void drawStatus(GuiGraphicsExtractor g, SettingsModel.Setting s, int cx, int cy, int cw) {
      int color = s.valueColor != null ? s.valueColor.getAsInt() : this.col(UiStyle.Role.MUTED);
      this.st.statusBack(g, cx, cy, cw, CTRL_H, color, this.alpha);
      g.fill(cx + 5, cy + 6, cx + 9, cy + 10, Ui.withAlpha(color, this.alpha));
      this.text(g, this.fit(s.value.get(), cw - 16), cx + 13, midY(cy, CTRL_H), this.col(UiStyle.Role.TEXT), 1.0F);
   }

   /** Кнопка сброса 14×14 со значком RESET; рисуется только у изменённой строки. */
   private void drawReset(GuiGraphicsExtractor g, int mx, int my, SettingsModel.Setting s, int rx, int ry) {
      boolean over = mx >= rx && mx < rx + RESET_W && my >= ry && my < ry + RESET_W && my >= this.bodyTop && my < this.bodyBottom;
      float hv = this.st.ease(this.fx, k("rs", s.entry), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (this.st.vanilla()) {
         this.st.iconButton(g, rx, ry, RESET_W, RESET_W, Icons.RESET, hv, 0.0F, true, this.alpha);
      } else {
         this.st.miniButton(g, rx, ry, RESET_W, RESET_W, hv, 0.0F, false, this.alpha);
         Icons.RESET.draw(g, rx + (RESET_W - Icons.SIZE) / 2, ry + (RESET_W - Icons.SIZE) / 2, Ui.withAlpha(this.col(UiStyle.Role.CHANGED), this.alpha));
      }
      this.hit(rx, ry, rx + RESET_W, ry + RESET_W, "rs-" + s.entry, () -> SettingsModel.resetOne(s), null, true);
   }

   // ------------------------------------------------------------------ подвал

   private void drawFooter(GuiGraphicsExtractor g, int footerH, int maxLines) {
      int fy = this.y + this.h - footerH;
      if (this.st.vanilla()) {
         this.st.footerSeparator(g, this.x, fy, this.w, this.alpha);
      } else {
         this.st.bar(g, this.x, fy, this.w, footerH, this.alpha);
         this.st.divider(g, this.x, fy, this.w, this.alpha);
      }

      int tx = this.x + 8;
      int room = this.w - 16;
      List<String> lines = this.wrap(this.descriptionText(), room, maxLines);
      for (int i = 0; i < lines.size(); i++) {
         this.text(g, lines.get(i), tx, fy + 5 + i * 10, this.col(UiStyle.Role.MUTED), 1.0F);
      }
   }

   /** Описание наведённой настройки: причина недоступности, подсказка строки, текст .desc и умолчание. */
   private String descriptionText() {
      SettingsModel.Setting s = this.described;
      if (this.isSearching() && this.lines().isEmpty()) {
         return this.t("screen.voxymapaddon.ui.nothing");
      }

      if (s == null) {
         return this.t("screen.voxymapaddon.ui.hint");
      }

      StringBuilder sb = new StringBuilder();
      if (!s.isEnabled() && s.disabledHintKey != null) {
         sb.append(this.t(s.disabledHintKey));
      }

      String hint = s.hint != null ? s.hint.get() : null;
      if (hint != null && !hint.isEmpty()) {
         sb.append(sb.length() > 0 ? " " : "").append(hint);
      }

      String descKey = s.labelKey + ".desc";
      if (Language.getInstance().has(descKey)) {
         sb.append(sb.length() > 0 ? " " : "").append(this.t(descKey));
      }

      if (SettingsModel.changed(s) && s.defText != null) {
         sb.append(sb.length() > 0 ? " " : "").append(this.t("screen.voxymapaddon.ui.default")).append(": ").append(s.defText);
      }

      return sb.length() > 0 ? sb.toString() : this.t(s.labelKey);
   }

   /** Перенос по словам в maxLines строк; хвост последней строки обрезается многоточием. */
   private List<String> wrap(String text, int maxW, int maxLines) {
      Font f = this.font();
      List<String> out = new ArrayList<>();
      StringBuilder line = new StringBuilder();
      String[] words = text.split(" ");
      for (int i = 0; i < words.length; i++) {
         String word = words[i];
         String tryLine = line.length() == 0 ? word : line + " " + word;
         if (f.width(tryLine) <= maxW || line.length() == 0) {
            line = new StringBuilder(tryLine);
            continue;
         }

         if (out.size() == maxLines - 1) {
            // последняя строка: всё оставшееся одной строкой с многоточием
            StringBuilder rest = new StringBuilder(line);
            for (int j = i; j < words.length; j++) {
               rest.append(' ').append(words[j]);
            }

            out.add(this.fit(rest.toString(), maxW));
            return out;
         }

         out.add(line.toString());
         line = new StringBuilder(word);
      }

      if (line.length() > 0) {
         out.add(this.fit(line.toString(), maxW));
      }

      return out;
   }

   // ================================================================== ввод

   public boolean contains(double mx, double my) {
      return mx >= this.x && mx < this.x + this.w && my >= this.y && my < this.y + this.h;
   }

   public boolean mouseClicked(double mx, double my, int button) {
      // любой клик отменяет ожидание клавиши; строка клавиши при отпускании включит его заново
      SettingsModel.cancelCapture();
      if (!this.contains(mx, my)) {
         this.searchFocus = false;
         return false;
      }

      boolean inBody = my >= this.bodyTop && my < this.bodyBottom;
      this.searchFocus = false;
      for (int i = this.hits.size() - 1; i >= 0; i--) {
         Hit hit = this.hits.get(i);
         if (hit.inBody() && !inBody) {
            continue;
         }

         if (hit.contains(mx, my)) {
            if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
               if (hit.right() != null) {
                  hit.right().run();
                  if (!hit.silent()) {
                     this.st.click();
                  }

                  return true;
               }

               continue;
            }

            if (hit.id().startsWith("search")) {
               hit.click().run();
               if (hit.id().equals("search-clear")) {
                  this.st.click();
               }

               return true;
            }

            this.pressedId = hit.id();
            this.pendingClick = hit;
            return true;
         }
      }

      return true;
   }

   public boolean mouseReleased(double mx, double my, int button) {
      Hit hit = this.pendingClick;
      this.pendingClick = null;
      this.pressedId = null;
      if (hit != null && hit.contains(mx, my) && hit.click() != null) {
         hit.click().run();
         if (!hit.silent()) {
            this.st.click();
         }

         return true;
      }

      return this.contains(mx, my);
   }

   public boolean mouseScrolled(double mx, double my, double dy) {
      if (!this.contains(mx, my)) {
         return false;
      }

      // колесо — 3 строки за щелчок
      this.scrollTarget -= (float)dy * 3.0F * (ROW_H + ROW_GAP);
      return true;
   }

   public boolean keyPressed(int key, boolean control) {
      if (SettingsModel.captureKey(key)) {
         return true;
      }

      if (this.searchFocus) {
         if (key == InputConstants.KEY_ESCAPE) {
            if (this.search.isEmpty()) {
               this.searchFocus = false;
            } else {
               this.search = "";
            }

            return true;
         }

         if (key == InputConstants.KEY_BACKSPACE && !this.search.isEmpty()) {
            this.search = this.search.substring(0, this.search.length() - 1);
            this.scrollTarget = 0.0F;
            return true;
         }

         if (control && key == InputConstants.KEY_V) {
            String clip = this.mc.keyboardHandler.getClipboard();
            if (clip != null) {
               this.search = (this.search + clip.replaceAll("[\\r\\n]", " ")).substring(0, Math.min(40, (this.search + clip).length()));
            }

            return true;
         }

         return key == InputConstants.KEY_RETURN;
      }

      if (control && key == InputConstants.KEY_F) {
         this.searchFocus = true;
         return true;
      }

      return false;
   }

   public boolean charTyped(int codepoint) {
      if (SettingsModel.isCapturing()) {
         return true;
      }

      if (this.searchFocus && codepoint >= 32 && this.search.length() < 40) {
         this.search = this.search + new String(Character.toChars(codepoint));
         this.scrollTarget = 0.0F;
         return true;
      }

      return false;
   }
}
