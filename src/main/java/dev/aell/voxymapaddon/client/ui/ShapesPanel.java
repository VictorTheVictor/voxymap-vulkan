package dev.aell.voxymapaddon.client.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.shapes.ShapeDraft;
import dev.aell.voxymapaddon.client.shapes.ShapeParams;
import dev.aell.voxymapaddon.client.shapes.ShapeRecord;
import dev.aell.voxymapaddon.client.shapes.ShapeSampler;
import dev.aell.voxymapaddon.client.shapes.ShapeStore;
import dev.aell.voxymapaddon.client.shapes.ShapeType;
import dev.aell.voxymapaddon.client.shapes.ShapesConfig;
import dev.aell.voxymapaddon.client.shapes.ShareCode;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Панель «Фигуры из меток» поверх карты: выбор фигуры, размер, поворот, плотность, цвет, имя и символ, центр, инструменты
 * «Двигать/Размер» прямо по карте, код для обмена и список нарисованных фигур. Рисует метки в мире нашей карты.
 */
public final class ShapesPanel {
   public interface Host {
      String worldId();

      int playerY();

      void message(String text);
   }

   public static final int TOOL_PAN = 0;
   public static final int TOOL_MOVE = 1;
   public static final int TOOL_SIZE = 2;

   private record Hit(int x0, int y0, int x1, int y1, String id, Runnable click) {
      boolean contains(double x, double y) {
         return x >= this.x0 && x < this.x1 && y >= this.y0 && y < this.y1;
      }
   }

   private static final Map<ShapeType, List<double[]>> DOTS = new EnumMap<>(ShapeType.class);

   private final Minecraft mc = Minecraft.getInstance();
   private final Host host;
   private final Fx fx = new Fx();
   private final List<Hit> hits = new ArrayList<>();
   private ShapeDraft draft;
   private boolean open;
   private boolean showList;
   private int tool = TOOL_MOVE;
   private float scroll;
   private float scrollTarget;
   private float contentHeight;
   private String focus;
   private final Map<String, String> buffers = new java.util.HashMap<>();
   private String dragId;
   private String pressedId;
   private Hit pending;
   private long confirmUntil;
   private int px;
   private int py;
   private int pw;
   private int ph;
   private int viewTop;
   private int viewBottom;
   private float alpha = 1.0F;
   private long openedAt;

   public ShapesPanel(Host host) {
      this.host = host;
   }

   public boolean isOpen() {
      return this.open;
   }

   public ShapeDraft draft() {
      return this.draft;
   }

   public int tool() {
      return this.tool;
   }

   public boolean hasFocus() {
      return this.focus != null;
   }

   public void open(int centerX, int centerZ) {
      this.open = true;
      this.openedAt = System.nanoTime();
      if (this.draft == null) {
         this.draft = ShapeDraft.fromConfig(centerX, centerZ);
      } else {
         this.draft.setCenter(centerX, centerZ);
      }

      this.buffers.clear();
      this.scroll = this.scrollTarget = 0.0F;
   }

   public void toggle(int centerX, int centerZ) {
      if (this.open) {
         this.close();
      } else {
         this.open(centerX, centerZ);
      }
   }

   public void close() {
      this.open = false;
      this.focus = null;
      this.dragId = null;
   }

   public boolean contains(double mx, double my) {
      return this.open && mx >= this.px && mx < this.px + this.pw && my >= this.py && my < this.py + this.ph;
   }

   private static String t(String key) {
      return Component.translatable(key).getString();
   }

   private static String t(String key, Object... args) {
      return Component.translatable(key, args).getString();
   }

   private static UiStyle st() {
      return UiStyles.current();
   }

   /** Анимации по дизайну: в ванильном без них. */
   private float ease(Object key, float target, float ms) {
      return st().ease(this.fx, key, target, ms);
   }

   private float spring(Object key, float target, float response, float damping) {
      return st().spring(this.fx, key, target, response, damping);
   }

   private static int txt(int aell, int vanilla) {
      return st().vanilla() ? vanilla : aell;
   }

   private int c(int color) {
      return Ui.withAlpha(color, this.alpha);
   }

   private int c(int color, float k) {
      return Ui.withAlpha(color, this.alpha * k);
   }

   private static Object k(Object... parts) {
      return java.util.Arrays.asList(parts);
   }

   private String fit(String s, int max) {
      Font f = this.mc.font;
      if (f.width(s) <= max) {
         return s;
      }

      int end = s.length();
      while (end > 1 && f.width(s.substring(0, end) + "…") > max) {
         end--;
      }

      return s.substring(0, Math.max(1, end)) + "…";
   }

   // ================================================================== карта: инструменты

   /** Левый клик/перетаскивание по карте с активным инструментом. true — клик забрала фигура. */
   public boolean mapPointer(int blockX, int blockZ) {
      if (!this.open || this.tool == TOOL_PAN) {
         return false;
      }

      if (this.tool == TOOL_MOVE) {
         this.draft.setCenter(blockX, blockZ);
      } else {
         this.draft.setCorner(blockX, blockZ);
      }

      this.syncBuffers();
      return true;
   }

   private void syncBuffers() {
      if (!"w".equals(this.focus)) {
         this.buffers.put("w", ShapeDraft.fmt(this.draft.width));
      }

      if (!"h".equals(this.focus)) {
         this.buffers.put("h", ShapeDraft.fmt(this.draft.height));
      }

      if (!"x".equals(this.focus)) {
         this.buffers.put("x", Integer.toString(this.draft.centerX));
      }

      if (!"z".equals(this.focus)) {
         this.buffers.put("z", Integer.toString(this.draft.centerZ));
      }

      if (!"name".equals(this.focus)) {
         this.buffers.put("name", this.draft.name);
      }

      if (!"sym".equals(this.focus)) {
         this.buffers.put("sym", this.draft.symbol);
      }
   }

   // ================================================================== рисование

   public void render(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, int availableHeight, float alpha) {
      if (!this.open) {
         return;
      }

      this.fx.frame();
      boolean vanilla = st().vanilla();
      float t = vanilla ? 1.0F : Math.min(1.0F, (System.nanoTime() - this.openedAt) / 2.4E8F);
      float e = 1.0F - (1.0F - t) * (1.0F - t) * (1.0F - t);
      this.alpha = Math.max(0.0F, Math.min(1.0F, alpha)) * e;
      this.hits.clear();
      this.syncBuffers();
      this.px = x;
      this.pw = w;
      int pad = 12;
      float content = this.showList ? 60.0F + 34.0F * Math.max(1, ShapeStore.get().forWorld(this.host.worldId()).size()) : 462.0F;
      this.contentHeight = content;
      this.ph = (int)Math.min(availableHeight, content + 54);
      this.py = y;
      int slide = vanilla ? 0 : Math.round((1.0F - e) * 12.0F);
      g.pose().pushMatrix();
      g.pose().translate(0.0F, -slide);
      Ui.Accent ac = Ui.PINK_SHAPES;
      if (vanilla) {
         // ваниль: внутримировой фон списка, белый заголовок и разделитель шапки
         st().bigPanel(g, this.px, this.py, this.pw, this.ph, this.alpha);
         g.text(this.mc.font, t("voxymap.shapes.title"), this.px + pad, this.py + 15, 0xFFFFFFFF);
         st().headerSeparator(g, this.px, this.py + 36, this.pw, this.alpha);
      } else {
         Shape.glass(g, this.px, this.py, this.pw, this.ph, Ui.R_PANEL, this.c(Ui.PANEL_GLASS), Shape.KIND_PANEL);
         // шапка
         Glyphs.cube(g, this.px + pad + 10, this.py + 22, 8.0F, ac, this.alpha);
         g.text(this.mc.font, Component.literal(t("voxymap.shapes.title")).withStyle(net.minecraft.ChatFormatting.BOLD), this.px + pad + 28, this.py + 14, this.c(Ui.TEXT));
      }

      this.closeButton(g, mx, my);
      this.viewTop = this.py + 40;
      this.viewBottom = this.py + this.ph - 8;
      float maxScroll = Math.max(0.0F, content - (this.viewBottom - this.viewTop));
      this.scrollTarget = Math.max(0.0F, Math.min(maxScroll, this.scrollTarget));
      this.scroll = this.ease("scroll", this.scrollTarget, 90.0F);
      g.enableScissor(this.px + 2, this.viewTop, this.px + this.pw - 2, this.viewBottom);
      if (this.showList) {
         this.drawList(g, mx, my, (int)(this.viewTop - this.scroll), pad);
      } else {
         this.drawForm(g, mx, my, (int)(this.viewTop - this.scroll), pad);
      }

      g.disableScissor();
      if (vanilla && maxScroll > 0.0F) {
         // ваниль: полоса прокрутки у правого края
         int track = this.viewBottom - this.viewTop;
         int thumbH = Math.max(18, (int)(track * (float)track / content));
         int thumbY = this.viewTop + (int)((track - thumbH) * (this.scroll / maxScroll));
         st().scrollbar(g, this.px + this.pw - st().scrollbarWidth() - 2, this.viewTop, this.viewBottom, thumbY, thumbH, this.alpha);
      }

      g.pose().popMatrix();
   }

   private void closeButton(GuiGraphicsExtractor g, int mx, int my) {
      int bx = this.px + this.pw - 12 - 22;
      int by = this.py + 10;
      boolean over = mx >= bx && mx < bx + 22 && my >= by && my < by + 22;
      if (st().vanilla()) {
         st().labelButton(g, this.mc.font, bx, by, 22, 22, "×", over ? 1.0F : 0.0F, true, this.alpha);
         this.hits.add(new Hit(bx, by, bx + 22, by + 22, "close", this::close));
         return;
      }

      float hv = this.ease("close", over ? 1.0F : 0.0F, Ui.HOVER_MS);
      Shape.fill(g, bx, by, 22, 22, 11, this.c(Ui.mix(Ui.ROW, Ui.ROW_HOVER, hv)));
      g.centeredText(this.mc.font, "×", bx + 11, by + 7, this.c(Ui.TEXT));
      this.hits.add(new Hit(bx, by, bx + 22, by + 22, "close", this::close));
   }

   private void drawForm(GuiGraphicsExtractor g, int mx, int my, int y0, int pad) {
      int x = this.px + pad;
      int w = this.pw - pad * 2;
      int y = y0;
      // сетка фигур
      ShapeType[] types = ShapeType.values();
      int cell = 34;
      int cols = Math.max(4, w / (cell + 3));
      for (int i = 0; i < types.length; i++) {
         int cx = x + (i % cols) * (cell + 3);
         int cy = y + (i / cols) * (cell + 3);
         this.shapeCell(g, mx, my, types[i], cx, cy, cell);
      }

      y += ((types.length + cols - 1) / cols) * (cell + 3) + 6;

      // размер
      int half = (w - 40 - 8) / 2;
      this.label(g, t("voxymap.shapes.width_short"), x, y + 7);
      this.field(g, mx, my, "w", x + 14, y, half - 14, true, false);
      this.label(g, t("voxymap.shapes.height_short"), x + half + 6, y + 7);
      this.field(g, mx, my, "h", x + half + 20, y, half - 14, true, false);
      this.lock(g, mx, my, x + w - 30, y);
      y += 32;

      // поворот
      this.slider(g, mx, my, "rot", x, y, w, t("voxymap.shapes.rotation", this.draft.rotation), this.draft.rotation / 359.0F, Ui.PINK_SHAPES);
      y += 30;

      // плотность
      this.densityRow(g, mx, my, x, y, w);
      y += 30;

      // цвет
      this.colors(g, mx, my, x, y, w);
      y += 32;

      // имя и символ
      int nameW = w - 64;
      this.field(g, mx, my, "name", x, y, nameW, false, false);
      this.field(g, mx, my, "sym", x + nameW + 6, y, 58, false, false);
      y += 32;

      // центр
      int cw = (w - 36 - 12) / 2;
      this.label(g, "X", x, y + 7);
      this.field(g, mx, my, "x", x + 12, y, cw - 8, true, true);
      this.label(g, "Z", x + cw + 8, y + 7);
      this.field(g, mx, my, "z", x + cw + 20, y, cw - 8, true, true);
      this.iconButton(g, mx, my, "player", x + w - 30, y, "@", t("voxymap.shapes.center_player"), () -> {
         this.draft.centerAtPlayer();
         this.syncBuffers();
      });
      y += 34;

      // инструменты
      this.tools(g, mx, my, x, y, w);
      y += 34;

      // сводка
      String summary = t("voxymap.shapes.summary.points", this.draft.pointCount()) + " · " + t("voxymap.shapes.summary.size", ShapeDraft.fmt(this.draft.width), ShapeDraft.fmt(this.draft.height));
      g.text(this.mc.font, this.fit(summary, w), x + 2, y, this.c(this.draft.capped() ? txt(Ui.AMBER.top(), 0xFFFFFF55) : txt(Ui.TEXT_2, 0xFFA0A0A0)));
      if (this.draft.capped()) {
         g.text(this.mc.font, this.fit(t("voxymap.shapes.map.capped", ShapeSampler.MAX_POINTS), w), x + 2, y + 11, this.c(txt(Ui.AMBER.top(), 0xFFFFFF55)));
      }

      y += 26;

      // кнопки
      int drawW = w;
      this.button(g, mx, my, "draw", x, y, drawW, 30, t("voxymap.shapes.draw"), Ui.PINK_SHAPES, true, this::drawShape);
      y += 36;
      int third = (w - 8) / 3;
      this.button(g, mx, my, "copy", x, y, third, 26, "⧉", Ui.PURPLE, false, this::copyCode);
      this.button(g, mx, my, "paste", x + third + 4, y, third, 26, "⇩", Ui.PURPLE, false, this::pasteCode);
      int listCount = ShapeStore.get().forWorld(this.host.worldId()).size();
      this.button(g, mx, my, "list", x + (third + 4) * 2, y, third, 26, "≡ " + listCount, Ui.BLUE, false, () -> {
         this.showList = true;
         this.scrollTarget = 0.0F;
      });
   }

   private void drawList(GuiGraphicsExtractor g, int mx, int my, int y0, int pad) {
      int x = this.px + pad;
      int w = this.pw - pad * 2;
      int y = y0;
      this.button(g, mx, my, "back", x, y, 120, 26, t("voxymap.shapes.back"), Ui.PURPLE, false, () -> {
         this.showList = false;
         this.scrollTarget = 0.0F;
      });
      List<ShapeRecord> records = ShapeStore.get().forWorld(this.host.worldId());
      String clear = System.currentTimeMillis() < this.confirmUntil ? t("voxymap.shapes.clear_all.confirm", records.size()) : t("voxymap.shapes.clear_all", records.size());
      int cw = Math.min(w - 128, this.mc.font.width(clear) + 26);
      this.button(g, mx, my, "clear", x + w - cw, y, cw, 26, clear, Ui.RED, false, () -> {
         if (System.currentTimeMillis() < this.confirmUntil) {
            int removed = ShapeStore.get().removeAll(this.host.worldId());
            this.confirmUntil = 0L;
            this.host.message(t("voxymap.shapes.cleared", records.size(), removed));
         } else {
            this.confirmUntil = System.currentTimeMillis() + 3000L;
         }
      });
      y += 36;
      if (records.isEmpty()) {
         g.text(this.mc.font, this.fit(t("voxymap.shapes.list.empty"), w), x + 4, y + 6, this.c(txt(Ui.TEXT_3, 0xFFA0A0A0)));
         return;
      }

      for (ShapeRecord r : records) {
         boolean over = mx >= x && mx < x + w && my >= y && my < y + 30;
         float hv = this.ease(k("rec", r.id), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (st().vanilla()) {
            // ваниль: чёрная плашка записи, при наведении белая рамка
            g.fill(x, y, x + w, y + 30, this.c(0xFF000000));
            g.outline(x, y, w, 30, this.c(over ? 0xFFFFFFFF : 0xFF808080));
         } else {
            Shape.fill(g, x, y, w, 30, Ui.R_ROW, this.c(Ui.mix(Ui.ROW, Ui.ROW_HOVER, hv)));
         }

         g.text(this.mc.font, this.fit(r.displayName + " · " + r.waypointIds.size(), w - 90), x + 10, y + 5, this.c(txt(Ui.TEXT, 0xFFFFFFFF)));
         g.text(this.mc.font, this.fit(t("voxymap.shapes.list.entry", r.waypointIds.size(), r.centerX, r.centerZ, r.shapeType), w - 90), x + 10, y + 17, this.c(txt(Ui.TEXT_3, 0xFFA0A0A0)));
         this.button(g, mx, my, "cp" + r.id, x + w - 78, y + 3, 24, 24, "⧉", Ui.PURPLE, false, () -> {
            this.mc.keyboardHandler.setClipboard(ShareCode.encode(r));
            this.host.message(t("voxymap.shapes.copied", ShareCode.encode(r)));
         });
         this.button(g, mx, my, "rm" + r.id, x + w - 50, y + 3, 46, 24, "✕", Ui.RED, false, () -> {
            int removed = ShapeStore.get().remove(r);
            this.host.message(t("voxymap.shapes.erased", r.displayName, removed));
         });
         y += 34;
      }
   }

   // ------------------------------------------------------------------ виджеты

   private void label(GuiGraphicsExtractor g, String text, int x, int y) {
      g.text(this.mc.font, text, x, y, this.c(txt(Ui.TEXT_2, 0xFFA0A0A0)));
   }

   private void shapeCell(GuiGraphicsExtractor g, int mx, int my, ShapeType type, int cx, int cy, int size) {
      boolean sel = type == this.draft.type;
      boolean over = mx >= cx && mx < cx + size && my >= cy && my < cy + size;
      float hv = this.ease(k("cell", type), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      float on = this.ease(k("cell-on", type), sel ? 1.0F : 0.0F, Ui.SLIDE_MS);
      Ui.Accent ac = Ui.PINK_SHAPES;
      if (st().vanilla()) {
         // ваниль: плитка-кнопка, выбранная — «нажатая» (button_disabled) с жёлтыми точками
         st().selectedButton(g, this.mc.font, cx, cy, size, size, "", over ? 1.0F : 0.0F, sel, true, this.alpha);
      } else {
         Shape.fill(g, cx, cy, size, size, Ui.R_CTRL, this.c(Ui.mix(Ui.ROW, Ui.withAlpha(ac.left(), 0.35F), on)));
         Shape.stroke(g, cx, cy, size, size, Ui.R_CTRL, 1.0F, this.c(Ui.mix(Ui.withAlpha(0xFFFFFFFF, 0.10F + 0.2F * hv), ac.top(), on)));
      }

      int dot = st().vanilla() ? (sel ? 0xFFFFFF55 : 0xFFFFFFFF) : (sel ? ac.top() : (type.isHeart() ? 0xFFE38AA0 : 0xFFD8DEE6));
      double kx = (size - 10) / 2.0;
      for (double[] p : dots(type)) {
         int dx = cx + size / 2 + (int)Math.round(p[0] * kx);
         int dy = cy + size / 2 + (int)Math.round(p[1] * kx);
         g.fill(dx, dy, dx + 1, dy + 1, this.c(dot));
      }

      this.hits.add(new Hit(cx, cy, cx + size, cy + size, "cell" + type.id(), () -> {
         this.draft.selectType(type);
         this.syncBuffers();
      }));
   }

   private static List<double[]> dots(ShapeType t) {
      return DOTS.computeIfAbsent(t, type -> {
         ShapeSampler.Result r = ShapeSampler.sample(new ShapeParams(type, 0, 0, 1000, 1000 * type.defaultAspect(), 0, ShapeParams.DensityMode.COUNT, 44, 0));
         List<double[]> out = new ArrayList<>();
         for (ShapeSampler.Point p : r.points()) {
            out.add(new double[]{p.x() / 500.0, p.z() / 500.0});
         }

         return out;
      });
   }

   private void field(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, boolean numeric, boolean allowMinus) {
      boolean focused = id.equals(this.focus);
      boolean over = mx >= x && mx < x + w && my >= y && my < y + 24;
      float f = this.ease(k("fld", id), focused ? 1.0F : 0.0F, Ui.HOVER_MS);
      float hv = this.ease(k("fldh", id), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      boolean vanilla = st().vanilla();
      if (vanilla) {
         st().field(g, x, y, w, 24, focused || over ? 1.0F : 0.0F, this.alpha);
      } else {
         Shape.fill(g, x, y, w, 24, Ui.R_CTRL, this.c(Ui.mix(Ui.DEEP, 0x66000000, hv)));
         Shape.stroke(g, x, y, w, 24, Ui.R_CTRL, 1.0F, this.c(Ui.mix(Ui.EDGE, Ui.PINK_SHAPES.top(), f)));
      }

      String value = this.buffers.getOrDefault(id, "");
      String shown = this.fit(value, w - 18);
      g.text(this.mc.font, shown, x + 9, y + 8, this.c(txt(Ui.TEXT, 0xFFE0E0E0)));
      if (focused && (System.currentTimeMillis() / 500L) % 2L == 0L) {
         int cx = x + 9 + this.mc.font.width(shown);
         g.fill(cx, y + 6, cx + 1, y + 18, this.c(txt(Ui.PINK_SHAPES.top(), 0xFFFFFFFF)));
      }

      this.hits.add(new Hit(x, y, x + w, y + 24, "f-" + id, () -> {
         this.focus = id;
         this.fieldAllowMinus = allowMinus;
         this.fieldNumeric = numeric;
      }));
   }

   private boolean fieldNumeric;
   private boolean fieldAllowMinus;

   private void lock(GuiGraphicsExtractor g, int mx, int my, int x, int y) {
      boolean on = this.draft.lockAspect;
      float k = this.ease("lock", on ? 1.0F : 0.0F, Ui.SLIDE_MS);
      this.iconButtonState(g, mx, my, "lock", x, y, on ? "=" : "≠", on ? t("voxymap.shapes.lock.on") : t("voxymap.shapes.lock.off"), k, () -> {
         this.draft.setLockAspect(!this.draft.lockAspect);
         this.syncBuffers();
      });
   }

   private void iconButton(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, String glyph, String tip, Runnable click) {
      this.iconButtonState(g, mx, my, id, x, y, glyph, tip, 0.0F, click);
   }

   private void iconButtonState(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, String glyph, String tip, float on, Runnable click) {
      boolean over = mx >= x && mx < x + 26 && my >= y && my < y + 24;
      if (st().vanilla()) {
         st().selectedButton(g, this.mc.font, x, y, 26, 24, glyph, over ? 1.0F : 0.0F, on > 0.5F, true, this.alpha);
         this.hits.add(new Hit(x, y, x + 26, y + 24, "ib-" + id, click));
         return;
      }

      float hv = this.ease(k("ib", id), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      Shape.fill(g, x, y, 26, 24, Ui.R_CTRL, this.c(Ui.mix(Ui.mix(Ui.ROW, Ui.ROW_HOVER, hv), Ui.withAlpha(Ui.PINK_SHAPES.left(), 0.45F), on)));
      g.centeredText(this.mc.font, glyph, x + 13, y + 8, this.c(Ui.TEXT));
      this.hits.add(new Hit(x, y, x + 26, y + 24, "ib-" + id, click));
   }

   private void slider(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, String text, float value, Ui.Accent ac) {
      if (st().vanilla()) {
         // ваниль: ползунок AbstractSliderButton со значением по центру
         boolean dragging = id.equals(this.dragId);
         boolean overV = mx >= x && mx < x + w && my >= y && my < y + 20;
         st().sliderWithValue(g, this.mc.font, x, y, w, 20, Math.max(0.0F, Math.min(1.0F, value)), dragging || overV ? 1.0F : 0.0F, this.fit(text, w - 12), this.alpha);
         this.sliderBounds.put(id, new int[]{x + 4, w - 8});
         this.hits.add(new Hit(x, y, x + w, y + 20, "sl-" + id, () -> {
            this.dragId = id;
            this.dragSlider(id, mx);
         }));
         return;
      }

      g.text(this.mc.font, this.fit(text, w), x + 2, y, this.c(Ui.TEXT_2));
      int ty = y + 16;
      int tw = w - 6;
      boolean drag = id.equals(this.dragId);
      boolean over = mx >= x && mx < x + w && my >= ty - 6 && my < ty + 12;
      float grow = this.ease(k("sl", id), drag || over ? 1.0F : 0.0F, 140.0F);
      float th = 5.0F + 4.0F * grow;
      Shape.fill(g, x + 3, ty + 3 - th / 2.0F, tw, th, th / 2.0F, this.c(Ui.TRACK));
      float fillW = Math.max(0.0F, Math.min(1.0F, value)) * tw;
      Shape.fill(g, x + 3, ty + 3 - th / 2.0F, fillW, th, th / 2.0F, this.c(ac.left()));
      float tr = 7.0F + 1.5F * grow;
      Shape.fill(g, x + 3 + fillW - tr, ty + 3 - tr, tr * 2, tr * 2, tr, this.c(0xFFF4F4FA));
      this.sliderBounds.put(id, new int[]{x + 3, tw});
      this.hits.add(new Hit(x, ty - 6, x + w, ty + 14, "sl-" + id, () -> {
         this.dragId = id;
         this.dragSlider(id, mx);
      }));
   }

   private final Map<String, int[]> sliderBounds = new java.util.HashMap<>();

   private void dragSlider(String id, double mouseX) {
      int[] b = this.sliderBounds.get(id);
      if (b == null) {
         return;
      }

      float v = (float)Math.max(0.0, Math.min(1.0, (mouseX - b[0]) / (double)b[1]));
      switch (id) {
         case "rot" -> {
            this.draft.setRotation(Math.round(v * 359.0F));
         }
         case "dens" -> {
            int min = this.draft.densityMin();
            int max = this.draft.densityMax();
            this.draft.setDensityValue(min + Math.round(v * (max - min)));
         }
         default -> {
         }
      }
   }

   public boolean mouseDragged(double mx, double my) {
      if (this.dragId != null) {
         this.dragSlider(this.dragId, mx);
         return true;
      }

      return false;
   }

   private void densityRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w) {
      boolean count = this.draft.densityMode == ShapeParams.DensityMode.COUNT;
      String text = count ? t("voxymap.shapes.density.count", this.draft.count) : t("voxymap.shapes.density.spacing", this.draft.spacing);
      int chipW = 44;
      this.button(g, mx, my, "dmode", x + w - chipW, y - 4, chipW, 22, count ? "#" : "↔", Ui.PINK_SHAPES, false, this.draft::toggleDensityMode);
      float v = (this.draft.densityValue() - this.draft.densityMin()) / (float)(this.draft.densityMax() - this.draft.densityMin());
      this.slider(g, mx, my, "dens", x, y, w - chipW - 8, text, v, Ui.PINK_SHAPES);
   }

   private void colors(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w) {
      int[] palette = WaypointManager.palette();
      int n = palette.length + 1;
      int size = Math.min(22, (w - 4 * (n - 1)) / n);
      boolean vanilla = st().vanilla();
      for (int i = -1; i < palette.length; i++) {
         int cx = x + (i + 1) * (size + 4);
         boolean sel = this.draft.colorIndex == i;
         boolean over = mx >= cx && mx < cx + size && my >= y && my < y + size;
         float on = this.ease(k("col", i), sel ? 1.0F : 0.0F, Ui.SLIDE_MS);
         float hv = this.ease(k("colh", i), over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (vanilla) {
            // ваниль: квадрат цвета в чёрной рамке, выбранный — белая рамка, без роста
            g.fill(cx - 1, y - 1, cx + size + 1, y + size + 1, this.c(sel ? 0xFFFFFFFF : (over ? 0xFFA0A0A0 : 0xFF000000)));
            if (i == -1) {
               for (int r = 0; r < 4; r++) {
                  int col = new int[]{0xFFEF4444, 0xFFFACC15, 0xFF22C55E, 0xFF3B82F6}[r];
                  g.fill(cx + r * size / 4, y, cx + (r + 1) * size / 4, y + size, this.c(col));
               }
            } else {
               g.fill(cx, y, cx + size, y + size, this.c(palette[i] | 0xFF000000));
            }

            int idx = i;
            this.hits.add(new Hit(cx, y, cx + size, y + size, "col" + i, () -> this.draft.colorIndex = idx));
            continue;
         }

         float grow = 1.0F + 0.12F * Math.max(on, hv);
         float s = size * grow;
         float ox = cx - (s - size) / 2.0F;
         float oy = y - (s - size) / 2.0F;
         if (i == -1) {
            // радуга: полоски цветов
            for (int r = 0; r < 4; r++) {
               int col = new int[]{0xFFEF4444, 0xFFFACC15, 0xFF22C55E, 0xFF3B82F6}[r];
               Shape.fill(g, ox + r * s / 4.0F, oy, s / 4.0F + 1, s, 0, this.c(col));
            }

            Shape.stroke(g, ox, oy, s, s, s * 0.4F, 3.0F, this.c(Ui.PANEL));
         } else {
            Shape.fill(g, ox, oy, s, s, s * 0.35F, this.c(palette[i]));
         }

         if (on > 0.02F) {
            Shape.stroke(g, ox - 2, oy - 2, s + 4, s + 4, s * 0.45F, 1.5F, this.c(0xFFFFFFFF, on));
         }

         int index = i;
         this.hits.add(new Hit(cx, y, cx + size, y + size, "col" + i, () -> this.draft.colorIndex = index));
      }
   }

   private void tools(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w) {
      String[] names = {t("voxymap.shapes.map.tool.pan"), t("voxymap.shapes.map.tool.move"), t("voxymap.shapes.map.tool.resize")};
      int seg = (w - 8) / 3;
      if (st().vanilla()) {
         // ваниль: три кнопки подряд, выбранная — нажатая с подчёркиванием
         for (int i = 0; i < 3; i++) {
            int sx = x + 4 + i * seg;
            boolean overV = mx >= sx && mx < sx + seg && my >= y && my < y + 26;
            st().selectedButton(g, this.mc.font, sx, y, seg, 26, this.fit(names[i], seg - 6), overV ? 1.0F : 0.0F, i == this.tool, true, this.alpha);
            int index = i;
            this.hits.add(new Hit(sx, y, sx + seg, y + 26, "tool" + i, () -> this.tool = index));
         }

         return;
      }

      Shape.fill(g, x, y, seg * 3 + 8, 26, Ui.R_CARD, this.c(Ui.DEEP));
      Shape.stroke(g, x, y, seg * 3 + 8, 26, Ui.R_CARD, 1.0F, this.c(Ui.EDGE));
      float hx = this.spring("tool", x + 4 + this.tool * seg, 300.0F, 0.72F);
      Shape.fill(g, hx, y + 3, seg, 20, Ui.R_CTRL, this.c(Ui.withAlpha(Ui.PINK_SHAPES.left(), 0.40F)));
      Shape.stroke(g, hx, y + 3, seg, 20, Ui.R_CTRL, 1.0F, this.c(Ui.withAlpha(Ui.PINK_SHAPES.top(), 0.75F)));
      for (int i = 0; i < 3; i++) {
         int sx = x + 4 + i * seg;
         boolean over = mx >= sx && mx < sx + seg && my >= y && my < y + 26;
         float hv = this.ease(k("toolh", i), over && i != this.tool ? 1.0F : 0.0F, Ui.HOVER_MS);
         g.centeredText(this.mc.font, this.fit(names[i], seg - 6), sx + seg / 2, y + 9, this.c(Ui.mix(i == this.tool ? Ui.TEXT : Ui.TEXT_2, Ui.TEXT, hv)));
         int index = i;
         this.hits.add(new Hit(sx, y, sx + seg, y + 26, "tool" + i, () -> this.tool = index));
      }
   }

   private void button(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, int h, String text, Ui.Accent ac, boolean primary, Runnable click) {
      boolean over = mx >= x && mx < x + w && my >= y && my < y + h;
      if (st().vanilla()) {
         st().labelButton(g, this.mc.font, x, y, w, h, this.fit(text, w - 12), over ? 1.0F : 0.0F, true, this.alpha);
         this.hits.add(new Hit(x, y, x + w, y + h, "b-" + id, click));
         return;
      }

      float hv = this.ease(k("btn", id), over ? 1.0F : 0.0F, Ui.HOVER_MS);
      float press = this.ease(k("btnp", id), id.equals(this.pressedId) ? 1.0F : 0.0F, 80.0F);
      float r = Ui.R_CTRL;
      if (primary) {
         int base = Ui.mix(ac.left(), ac.top(), hv * 0.5F);
         Shape.fill(g, x, y, w, h, r, this.c(Ui.darken(base, press * 0.25F)));
         Shape.stroke(g, x, y, w, h, r, 1.0F, this.c(Ui.withAlpha(ac.top(), 0.8F)));
         g.centeredText(this.mc.font, this.fit(text, w - 12), x + w / 2, y + (h - 8) / 2, this.c(0xFFFFFFFF));
      } else {
         Shape.fill(g, x, y, w, h, r, this.c(Ui.mix(Ui.ROW, Ui.withAlpha(ac.left(), 0.30F), Math.max(hv, press))));
         Shape.stroke(g, x, y, w, h, r, 1.0F, this.c(Ui.mix(Ui.EDGE, ac.top(), hv)));
         g.centeredText(this.mc.font, this.fit(text, w - 12), x + w / 2, y + (h - 8) / 2, this.c(Ui.TEXT));
      }

      this.hits.add(new Hit(x, y, x + w, y + h, "b-" + id, click));
   }

   // ------------------------------------------------------------------ действия

   private void drawShape() {
      String world = this.host.worldId();
      if (this.draft.pointCount() < 3) {
         this.host.message(t("voxymap.shapes.too_few"));
         return;
      }

      ShapeRecord record = this.draft.drawInto(world, this.host.playerY());
      if (record != null) {
         this.host.message(t("voxymap.shapes.map.drawn", record.displayName, record.waypointIds.size()));
      }
   }

   private void copyCode() {
      String code = ShareCode.encode(this.draft);
      this.mc.keyboardHandler.setClipboard(code);
      this.host.message(t("voxymap.shapes.copied", code));
   }

   private void pasteCode() {
      if (ShareCode.apply(this.mc.keyboardHandler.getClipboard(), this.draft)) {
         this.syncBuffers();
         this.host.message(t("voxymap.shapes.pasted", this.draft.centerX, this.draft.centerZ));
      } else {
         this.host.message(t("voxymap.shapes.paste_failed"));
      }
   }

   // ================================================================== ввод

   public boolean mouseClicked(double mx, double my, int button) {
      if (!this.contains(mx, my)) {
         this.focus = null;
         return false;
      }

      this.focus = null;
      boolean inView = my >= this.viewTop && my < this.viewBottom;
      for (int i = this.hits.size() - 1; i >= 0; i--) {
         Hit hit = this.hits.get(i);
         if (!hit.id().equals("close") && !inView) {
            continue;
         }

         if (hit.contains(mx, my + 0.0)) {
            this.pressedId = hit.id();
            if (hit.id().startsWith("sl-") || hit.id().startsWith("f-")) {
               hit.click().run();
               return true;
            }

            this.pending = hit;
            return true;
         }
      }

      return true;
   }

   public boolean mouseReleased(double mx, double my) {
      Hit hit = this.pending;
      this.pending = null;
      this.pressedId = null;
      boolean wasDragging = this.dragId != null;
      this.dragId = null;
      if (wasDragging) {
         st().sliderReleased();
      }

      if (hit != null && hit.contains(mx, my) && hit.click() != null) {
         st().click();
         hit.click().run();
         return true;
      }

      return wasDragging || this.contains(mx, my);
   }

   public boolean mouseScrolled(double mx, double my, double dy) {
      if (!this.contains(mx, my)) {
         return false;
      }

      this.scrollTarget -= (float)dy * 40.0F;
      return true;
   }

   public boolean keyPressed(int key, boolean control) {
      if (this.focus == null) {
         return false;
      }

      String id = this.focus;
      String value = this.buffers.getOrDefault(id, "");
      if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN) {
         this.focus = null;
         return true;
      }

      if (key == InputConstants.KEY_BACKSPACE) {
         if (!value.isEmpty()) {
            this.setField(id, value.substring(0, value.length() - 1));
         }

         return true;
      }

      if (control && key == InputConstants.KEY_V) {
         String clip = this.mc.keyboardHandler.getClipboard();
         if (clip != null) {
            for (int i = 0; i < clip.length(); i++) {
               this.typeChar(clip.codePointAt(i));
            }
         }

         return true;
      }

      return true;
   }

   public boolean charTyped(int codepoint) {
      if (this.focus == null) {
         return false;
      }

      this.typeChar(codepoint);
      return true;
   }

   private void typeChar(int cp) {
      String id = this.focus;
      if (id == null || cp < 32) {
         return;
      }

      String value = this.buffers.getOrDefault(id, "");
      boolean numeric = "w".equals(id) || "h".equals(id) || "x".equals(id) || "z".equals(id);
      boolean minus = "x".equals(id) || "z".equals(id);
      if (numeric && !(Character.isDigit(cp) || cp == '-' && minus && value.isEmpty())) {
         return;
      }

      int max = "sym".equals(id) ? 3 : ("name".equals(id) ? 28 : 9);
      if (value.length() >= max) {
         return;
      }

      this.setField(id, value + new String(Character.toChars(cp)));
   }

   private void setField(String id, String value) {
      this.buffers.put(id, value);
      switch (id) {
         case "w" -> {
            Double v = ShapeDraft.parseSize(value);
            if (v != null) {
               this.draft.setWidth(v);
               if (this.draft.lockAspect) {
                  this.buffers.put("h", ShapeDraft.fmt(this.draft.height));
               }
            }
         }
         case "h" -> {
            Double v = ShapeDraft.parseSize(value);
            if (v != null) {
               this.draft.setHeight(v);
            }
         }
         case "x" -> {
            Integer v = ShapeDraft.parseInt(value);
            if (v != null) {
               this.draft.setCenter(v, this.draft.centerZ);
            }
         }
         case "z" -> {
            Integer v = ShapeDraft.parseInt(value);
            if (v != null) {
               this.draft.setCenter(this.draft.centerX, v);
            }
         }
         case "name" -> this.draft.setName(value);
         case "sym" -> this.draft.symbol = value;
         default -> {
         }
      }
   }
}
