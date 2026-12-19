package dev.aell.voxymapaddon.client.ui;

import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.ui.style.UiStyle;
import dev.aell.voxymapaddon.client.ui.style.UiStyles;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Колонка режимов карты справа: 3D/2D, в 2D под ним выезжает «Поверхность / Пещеры» (нижние плитки плавно съезжают),
 * срез слоёв (кнопка и строка высоты с полем ввода), сетка чанков и сетка карт (в 2D, пополам в одном ряду), время суток и погода для 3D. Плитки одной
 * ширины, надписи ужимаются, если не помещаются. В 2D-пещерах строка высоты — высота пещер (подсвечена акцентом,
 * подсветка гаснет за 10 с), а «Слои» неактивны.
 */
public final class MapModeBar {
   public interface Host {
      boolean is2D();

      /** The old flat 2D map (classic controls) is showing: caves and the 2D grids belong to it, not to the top-down view. */
      default boolean flat2D() {
         return this.is2D();
      }

      void set2D(boolean on);

      boolean cave();

      void setCave(boolean on);

      /** Срез слоёв как в Litematica (и в 2D, и в 3D). */
      boolean layers();

      void setLayers(boolean on);

      int slice();

      void addSlice(int delta);

      /** Высота среза из поля ввода. */
      void setSlice(int y);

      boolean sliceAuto();

      void setSliceAuto(boolean on);

      boolean shapesOpen();

      void toggleShapes();

      /** Сетка чанков на 2D-карте. */
      boolean chunkGrid();

      void toggleChunkGrid();

      /** Сетка карт-предметов (128×128, для мап-артов) на 2D-карте. */
      boolean mapGrid();

      void toggleMapGrid();

      /** Время суток и погода, которые показывает 3D-карта. */
      String timeLabel();

      void stepTime(int dir);

      String weatherLabel();

      void stepWeather(int dir);

      /** Подсветка строки высоты акцентом (0…1): высота пещер только что изменилась. */
      float sliceAccent();

      /** Можно ли сейчас включить «Слои» (в 2D-пещерах — нет: высота занята пещерами). */
      boolean layersEnabled();

      /** Границы высоты среза (мин/макс Y показанного измерения). */
      int sliceMin();

      int sliceMax();

      /** Фокус на игроке в 3D (прозрачные блоки вокруг игрока). */
      boolean playerFocus();

      void togglePlayerFocus();

      /** Фокус включён, но цели нет в показанном измерении (пауза). */
      boolean focusSuspended();

      /** Имя цели фокуса; null — свой игрок. */
      String focusTargetName();

      /** Размер области фокуса, точек интерфейса. */
      double focusSize();

      /** Размер области фокуса: save = false — на лету при перетаскивании, true — с записью в файл. */
      void setFocusSize(double size, boolean save);
   }

   private record Hit(int x0, int y0, int x1, int y1, Runnable click, boolean silent) {
      Hit(int x0, int y0, int x1, int y1, Runnable click) {
         this(x0, y0, x1, y1, click, false);
      }

      boolean contains(double x, double y) {
         return x >= this.x0 && x < this.x1 && y >= this.y0 && y < this.y1;
      }
   }

   private static final int ROW_H = 22;
   private static final int GAP = 4;
   private static final int SLIDER_H = 18;
   private static final float CAVE_ROW_MS = 280.0F;
   /** Значок кнопки «Карты» — заполненная карта из игры. */
   private static final ItemStack MAP_ICON = MapIcon.STACK;

   private final Host host;
   private final Fx fx = new Fx();
   private UiStyle st = UiStyles.current();
   private final List<Hit> hits = new ArrayList<>();
   private int bx;
   private int by;
   private int bw;
   private int bh;
   /** Поле ввода высоты среза: идёт ли ввод и что набрано. */
   private boolean editing;
   /** Ползунок высоты: идёт ли перетаскивание и границы дорожки на экране. */
   private boolean sliderDrag;
   private int trackX;
   private int trackW;
   /** Ползунок размера фокуса: перетаскивание, дорожка и область. */
   private boolean focusDrag;
   private int focusTrackX;
   private int focusTrackW;
   private Hit focusHit;
   private final StringBuilder input = new StringBuilder();
   private long caretStart;

   public MapModeBar(Host host) {
      this.host = host;
   }

   private static String t(String key) {
      return Component.translatable(key).getString();
   }

   public boolean contains(double x, double y) {
      return x >= this.bx && x < this.bx + this.bw && y >= this.by && y < this.by + this.bh;
   }

   public boolean mouseClicked(double x, double y, int button) {
      if (button == 1 && this.sliceVisible() && this.sliderHit != null && this.sliderHit.contains(x, y)) {
         this.editing = false;
         this.sliderDrag = true;
         this.sliderTo(x);
         return true;
      }

      if (button == 1 && this.host.playerFocus() && !this.host.flat2D() && this.focusHit != null && this.focusHit.contains(x, y)) {
         this.editing = false;
         this.focusDrag = true;
         this.focusTo(x, false);
         return true;
      }

      for (int i = this.hits.size() - 1; i >= 0; i--) {
         Hit hit = this.hits.get(i);
         if (hit.contains(x, y)) {
            hit.click().run();
            if (!hit.silent()) {
               this.st.click();
            }

            return true;
         }
      }

      if (this.editing) {
         this.apply();
      }

      return this.contains(x, y);
   }

   private Hit sliderHit;

   /** Перетаскивание ползунка: работает и когда курсор ушёл с ряда. */
   public boolean mouseDragged(double x, double y) {
      if (this.sliderDrag) {
         this.sliderTo(x);
         return true;
      }

      if (this.focusDrag) {
         this.focusTo(x, false);
         return true;
      }

      return false;
   }

   public boolean mouseReleased() {
      boolean was = this.sliderDrag || this.focusDrag;
      if (was) {
         // ванильный ползунок щёлкает при отпускании
         this.st.sliderReleased();
      }

      this.sliderDrag = false;
      if (this.focusDrag) {
         this.focusDrag = false;
         // отпустили: записываем итоговое значение
         this.host.setFocusSize(this.host.focusSize(), true);
      }

      return was;
   }

   /** Размер фокуса по положению курсора на дорожке; живьём, запись — при отпускании. */
   private void focusTo(double x, boolean save) {
      if (this.focusTrackW <= 0) {
         return;
      }

      double k = Math.max(0.0, Math.min(1.0, (x - this.focusTrackX) / this.focusTrackW));
      this.host.setFocusSize(VoxyMapSettings.FOCUS_SIZE_MIN + k * (VoxyMapSettings.FOCUS_SIZE_MAX - VoxyMapSettings.FOCUS_SIZE_MIN), save);
   }

   private void sliderTo(double x) {
      int min = this.host.sliceMin();
      int max = this.host.sliceMax();
      if (max <= min || this.trackW <= 0) {
         return;
      }

      float k = (float)Math.max(0.0, Math.min(1.0, (x - this.trackX) / this.trackW));
      this.host.setSliceAuto(false);
      this.host.setSlice(min + Math.round(k * (max - min)));
   }

   private boolean sliceVisible() {
      return this.host.layers() || this.host.flat2D() && this.host.cave();
   }

   public boolean scrolled(double x, double y, double dy) {
      if (this.host.playerFocus() && !this.host.flat2D() && this.focusHit != null && this.focusHit.contains(x, y)) {
         // колесо над ползунком фокуса: шаг 10, сразу с записью
         this.host.setFocusSize(this.host.focusSize() + (dy > 0 ? 10.0 : -10.0), true);
         this.st.sliderReleased();
         return true;
      }

      if (this.contains(x, y) && this.sliceVisible()) {
         // колесо над колонкой листает слои: по одному блоку в срезе слоёв, по два в пещерах
         this.host.setSliceAuto(false);
         int step = this.host.layers() || this.sliderHit != null && this.sliderHit.contains(x, y) ? 1 : 2;
         this.host.addSlice(dy > 0 ? step : -step);
         return true;
      }

      return false;
   }

   // ------------------------------------------------------------------ поле ввода высоты

   /** Идёт ли ввод высоты среза (клавиатура принадлежит полю). */
   public boolean editing() {
      return this.editing;
   }

   private void startEditing() {
      this.editing = true;
      this.input.setLength(0);
      this.input.append(this.host.slice());
      this.caretStart = System.nanoTime();
   }

   private void apply() {
      this.editing = false;
      try {
         this.host.setSliceAuto(false);
         this.host.setSlice(Integer.parseInt(this.input.toString().trim()));
      } catch (NumberFormatException ignored) {
      }
   }

   public void cancelEditing() {
      this.editing = false;
   }

   /** Клавиши поля (коды SDL): Enter — применить, Esc — отменить, Backspace — стереть. true — клавиша съедена. */
   public boolean keyPressed(int keyCode) {
      if (!this.editing) {
         return false;
      }

      if (keyCode == 40 || keyCode == 88) {
         this.apply();
         this.st.click();
      } else if (keyCode == 41) {
         this.editing = false;
      } else if (keyCode == 42 && this.input.length() > 0) {
         this.input.setLength(this.input.length() - 1);
      }

      return true;
   }

   public boolean charTyped(int codepoint) {
      if (!this.editing) {
         return false;
      }

      boolean digit = codepoint >= '0' && codepoint <= '9';
      boolean minus = codepoint == '-' && this.input.isEmpty();
      if ((digit || minus) && this.input.length() < 5) {
         this.input.appendCodePoint(codepoint);
      }

      return true;
   }

   // ------------------------------------------------------------------ отрисовка

   /** Рисует колонку с левым краем colX, шириной colW от topY. Возвращает нижнюю границу. */
   public int render(GuiGraphicsExtractor g, int mx, int my, int colX, int topY, int colW, float alpha) {
      this.fx.frame();
      this.st = UiStyles.current();
      this.hits.clear();
      boolean is2D = this.host.is2D();
      int y = topY;
      this.bx = colX;
      this.by = topY;
      this.bw = colW;
      // «Поверхность / Пещеры» выезжает из-под 3D/2D при переходе в 2D; всё ниже съезжает вместе с ней
      // ход по времени с разгоном и торможением; сдвиг дробный (до точки экрана), а не целыми пикселями интерфейса
      boolean flat = this.host.flat2D();
      float caveIn = this.st.vanilla() ? (flat ? 1.0F : 0.0F) : Fx.inOut(this.fx.glide("cave-row", flat ? 1.0F : 0.0F, CAVE_ROW_MS, flat ? 1.0F : 0.0F));
      int viewBottom = y + ROW_H;
      if (caveIn > 0.01F) {
         float rowYf = viewBottom + GAP - (1.0F - caveIn) * (ROW_H + GAP);
         if (caveIn < 1.0F && System.getProperty("voxymap.animLog") != null) {
            dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.info(String.format(java.util.Locale.ROOT, "[VoxyMap] anim cave-row t=%d dt=%.1fms in=%.3f y=%.2f",
               System.nanoTime() / 1000000L % 100000L, this.fx.dt() * 1000.0F, caveIn, rowYf));
         }

         int rowY = (int)Math.floor(rowYf);
         g.enableScissor(colX - 2, viewBottom, colX + colW + 2, viewBottom + ROW_H + GAP + 2);
         int before = this.hits.size();
         g.pose().pushMatrix();
         g.pose().translate(0.0F, rowYf - rowY);
         this.segmented(
            g, mx, my, "layer", colX, rowY, colW, new String[]{t("screen.voxymapaddon.mode.surface"), t("screen.voxymapaddon.mode.cave")}, this.host.cave() ? 1 : 0,
            alpha * caveIn, i -> this.host.setCave(i == 1)
         );
         g.pose().popMatrix();
         g.disableScissor();
         if (caveIn < 0.9F) {
            // пока ряд выезжает, по нему не щёлкают
            this.hits.subList(before, this.hits.size()).clear();
         }
      }

      this.segmented(g, mx, my, "view", colX, y, colW, new String[]{"3D", "2D"}, is2D ? 1 : 0, alpha, i -> this.host.set2D(i == 1));
      y += ROW_H + GAP;
      float shift = (ROW_H + GAP) * caveIn;
      y += (int)Math.floor(shift);
      // всё ниже съезжает вместе с рядом пещер тем же дробным шагом
      g.pose().pushMatrix();
      g.pose().translate(0.0F, shift - (float)Math.floor(shift));
      // срез слоёв как в Litematica — отдельная кнопка, работает и в 2D, и в 3D; в 2D-пещерах неактивна
      this.toggle(g, mx, my, "layers", colX, y, colW, t("screen.voxymapaddon.mode.layers"), this.host.layers(), this.host.layersEnabled(), alpha, () -> {
         if (this.host.layersEnabled()) {
            this.host.setLayers(!this.host.layers());
         }
      });
      y += ROW_H + GAP;
      if (this.sliceVisible()) {
         this.sliceRow(g, mx, my, colX, y, colW, alpha);
         y += ROW_H + GAP;
         this.sliderRow(g, mx, my, colX, y, colW, alpha);
         y += SLIDER_H + GAP;
      } else {
         this.sliderHit = null;
         this.sliderDrag = false;
         if (this.editing) {
            this.editing = false;
         }
      }

      if (!flat) {
         String who = this.host.focusTargetName();
         boolean paused = this.host.playerFocus() && this.host.focusSuspended();
         String focusLabel = t("screen.voxymapaddon.mode.focus") + (who == null ? "" : ": " + who) + (paused ? " — " + t("screen.voxymapaddon.focus.paused") : "");
         this.toggle(g, mx, my, "focus", colX, y, colW, focusLabel, this.host.playerFocus(), !paused, alpha, this.host::togglePlayerFocus);
         y += ROW_H + GAP;
         if (this.host.playerFocus()) {
            this.focusSliderRow(g, mx, my, colX, y, colW, alpha);
            y += SLIDER_H + GAP;
         } else {
            this.focusHit = null;
            this.focusDrag = false;
         }
      } else {
         this.focusHit = null;
         this.focusDrag = false;
      }

      if (flat) {
         // «Чанки» и «Карты» — пополам в одном ряду, у «Карт» значок карты из игры
         int half = (colW - GAP) / 2;
         this.toggle(g, mx, my, "grid", colX, y, half, t("screen.voxymapaddon.mode.chunks"), this.host.chunkGrid(), true, alpha, this.host::toggleChunkGrid);
         this.itemToggle(
            g, mx, my, "map-grid", colX + half + GAP, y, colW - half - GAP, MAP_ICON, t("screen.voxymapaddon.mode.maps"), this.host.mapGrid(), alpha, this.host::toggleMapGrid
         );
         y += ROW_H + GAP;
      }

      this.stepper(g, mx, my, "time", colX, y, colW, t("screen.voxymapaddon.mode.time"), this.host.timeLabel(), alpha, this.host::stepTime);
      y += ROW_H + GAP;
      this.stepper(g, mx, my, "weather", colX, y, colW, t("screen.voxymapaddon.mode.weather"), this.host.weatherLabel(), alpha, this.host::stepWeather);
      y += ROW_H + GAP;
      g.pose().popMatrix();
      y -= GAP;
      this.bh = y - topY;
      return y;
   }

   /** Надпись по центру, при нехватке места — ужатая по ширине (не вылезает за плитку). */
   private void fitted(GuiGraphicsExtractor g, Font font, String text, float cx, int y, int maxW, int color, float alpha) {
      int w = font.width(text);
      if (w <= maxW || w == 0) {
         this.st.centered(g, font, text, Math.round(cx), y, color, alpha);
         return;
      }

      float k = Math.max(0.5F, maxW / (float)w);
      g.pose().pushMatrix();
      g.pose().translate(cx, y + 4.0F);
      g.pose().scale(k, k);
      this.st.centered(g, font, text, 0, -4, color, alpha);
      g.pose().popMatrix();
   }

   /** Ползунок высоты среза под строкой Y: плитка, дорожка, заливка до значения и ручка. */
   private void sliderRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, float alpha) {
      boolean van = this.st.vanilla();
      if (!van) {
         this.st.card(g, x, y, w, SLIDER_H, alpha);
         this.st.highlight(g, x, y, w, SLIDER_H, this.host.sliceAccent(), alpha);
         if (this.host.flat2D() && this.host.cave()) {
            this.st.goldOutline(g, x, y, w, SLIDER_H, alpha);
         }
      }

      this.trackX = x + this.st.sliderInset();
      this.trackW = w - this.st.sliderInset() * 2;
      int min = this.host.sliceMin();
      int max = this.host.sliceMax();
      float k = max > min ? Math.max(0.0F, Math.min(1.0F, (this.host.slice() - min) / (float)(max - min))) : 0.0F;
      boolean over = mx >= x && mx < x + w && my >= y && my < y + SLIDER_H;
      float hv = this.st.ease(this.fx, "slider-h", over || this.sliderDrag ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (van) {
         this.st.sliderWithValue(g, Minecraft.getInstance().font, x, y, w, SLIDER_H, k, hv, "Y " + this.host.slice(), alpha);
      } else {
         this.st.slider(g, x, y, w, SLIDER_H, k, hv, alpha);
      }

      this.sliderHit = new Hit(x, y, x + w, y + SLIDER_H, () -> { });
   }

   /** Ползунок размера области фокуса: тот же вид, что у ползунка высоты. */
   private void focusSliderRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, float alpha) {
      if (!this.st.sliderNeedsNoCard()) {
         this.st.card(g, x, y, w, SLIDER_H, alpha);
      }

      this.focusTrackX = x + this.st.sliderInset();
      this.focusTrackW = w - this.st.sliderInset() * 2;
      double min = VoxyMapSettings.FOCUS_SIZE_MIN;
      double max = VoxyMapSettings.FOCUS_SIZE_MAX;
      float k = (float)Math.max(0.0, Math.min(1.0, (this.host.focusSize() - min) / (max - min)));
      boolean over = mx >= x && mx < x + w && my >= y && my < y + SLIDER_H;
      float hv = this.st.ease(this.fx, "focus-slider-h", over || this.focusDrag ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (this.st.vanilla()) {
         this.st.sliderWithValue(g, Minecraft.getInstance().font, x, y, w, SLIDER_H, k, hv, t("screen.voxymapaddon.mode.focus") + ": " + Math.round(this.host.focusSize()), alpha);
      } else {
         this.st.slider(g, x, y, w, SLIDER_H, k, hv, alpha);
      }

      this.focusHit = new Hit(x, y, x + w, y + SLIDER_H, () -> { });
   }

   private void sliceRow(GuiGraphicsExtractor g, int mx, int my, int x, int y, int w, float alpha) {
      Font font = Minecraft.getInstance().font;
      // высота пещер только что изменилась — строка горит акцентом и гаснет
      boolean van = this.st.vanilla();
      if (!van) {
         this.st.card(g, x, y, w, ROW_H, alpha);
         this.st.highlight(g, x, y, w, ROW_H, this.host.sliceAccent(), alpha);
         if (this.host.flat2D() && this.host.cave()) {
            // режим пещер: постоянный золотистый контур плитки
            this.st.goldOutline(g, x, y, w, ROW_H, alpha);
         }
      }

      int step = this.host.layers() ? 1 : 8;
      this.roundButton(g, mx, my, "sl-", x + 2, y + 2, "−", alpha, () -> {
         this.host.setSliceAuto(false);
         this.host.addSlice(-step);
      });
      this.roundButton(g, mx, my, "sl+", x + 22, y + 2, "+", alpha, () -> {
         this.host.setSliceAuto(false);
         this.host.addSlice(step);
      });
      String autoText = t("screen.voxymapaddon.mode.auto");
      int chipW = Math.min(font.width(autoText) + 10, 40);
      int chipX = x + w - chipW - 3;
      boolean auto = this.host.sliceAuto();
      boolean overChip = mx >= chipX && mx < chipX + chipW && my >= y + 3 && my < y + ROW_H - 3;
      float hv = this.st.ease(this.fx, "auto-h", overChip ? 1.0F : 0.0F, Ui.HOVER_MS);
      float on = this.st.ease(this.fx, "auto-on", auto ? 1.0F : 0.0F, Ui.SLIDE_MS);
      if (van) {
         this.st.selectedButton(g, font, chipX, y + 3, chipW, ROW_H - 6, autoText, hv, auto, true, alpha);
      } else {
         this.st.chip(g, chipX, y + 3, chipW, ROW_H - 6, on, hv, alpha);
         this.fitted(g, font, autoText, chipX + chipW / 2.0F, y + (ROW_H - 8) / 2, chipW - 4, this.st.labelColor(hv, on, true), alpha);
      }

      this.hits.add(new Hit(chipX, y + 3, chipX + chipW, y + ROW_H - 3, () -> {
         this.editing = false;
         this.host.setSliceAuto(!this.host.sliceAuto());
      }));
      // поле высоты: щелчок — ввод числа, Enter — применить, Esc — отменить
      int fx0 = x + 42;
      int fw = chipX - 3 - fx0;
      boolean overField = mx >= fx0 && mx < fx0 + fw && my >= y + 3 && my < y + ROW_H - 3;
      float fh = this.st.ease(this.fx, "field-h", overField || this.editing ? 1.0F : 0.0F, Ui.HOVER_MS);
      this.st.field(g, fx0, y + 3, fw, ROW_H - 6, this.editing ? 1.0F : fh * 0.5F, alpha);
      String value;
      if (this.editing) {
         boolean caret = (System.nanoTime() - this.caretStart) / 500_000_000L % 2L == 0L;
         value = "Y " + this.input + (caret ? "_" : " ");
      } else {
         value = "Y " + this.host.slice();
      }

      this.fitted(g, font, value, fx0 + fw / 2.0F, y + (ROW_H - 8) / 2, fw - 4, this.st.color(UiStyle.Role.TEXT), alpha);
      this.hits.add(new Hit(fx0, y + 3, fx0 + fw, y + ROW_H - 3, () -> {
         if (this.editing) {
            this.apply();
         } else {
            this.startEditing();
         }
      }));
   }

   /** Строка «подпись: значение» со стрелками ‹ › по краям (время суток, погода). */
   private void stepper(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, String label, String value, float alpha, java.util.function.IntConsumer step) {
      Font font = Minecraft.getInstance().font;
      boolean van = this.st.vanilla();
      // ванильные кнопки на всю высоту плитки: по краям стрелки, между ними кнопка с подписью
      int arrow = van ? 20 : 16;
      int pad = van ? 0 : 2;
      if (van) {
         this.st.labelButton(g, font, x + arrow, y, w - arrow * 2, ROW_H, "", 0.0F, true, alpha);
      } else {
         this.st.card(g, x, y, w, ROW_H, alpha);
      }

      for (int dir = -1; dir <= 1; dir += 2) {
         int ax = dir < 0 ? x + pad : x + w - arrow - pad;
         boolean over = mx >= ax && mx < ax + arrow && my >= y + pad && my < y + ROW_H - pad;
         float hv = this.st.ease(this.fx, id + dir, over ? 1.0F : 0.0F, Ui.HOVER_MS);
         if (van) {
            this.st.labelButton(g, font, ax, y, arrow, ROW_H, dir < 0 ? "<" : ">", hv, true, alpha);
         } else {
            this.st.miniButton(g, ax, y + 2, arrow, ROW_H - 4, hv, hv, true, alpha);
            this.st.centered(g, font, dir < 0 ? "‹" : "›", ax + arrow / 2, y + (ROW_H - 8) / 2, this.st.labelColor(hv, 0.0F, true), alpha);
         }

         int d = dir;
         this.hits.add(new Hit(ax, y + pad, ax + arrow, y + ROW_H - pad, () -> step.accept(d)));
      }

      this.fitted(g, font, label + ": " + value, x + w / 2.0F, y + (ROW_H - 8) / 2, w - arrow * 2 - 8, this.st.color(UiStyle.Role.TEXT), alpha);
   }

   /** Плитка-выключатель; enabled = false — неактивна: надпись приглушена, без подсветки под курсором. */
   private void toggle(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, String label, boolean on, boolean enabled, float alpha, Runnable click) {
      Font font = Minecraft.getInstance().font;
      boolean over = enabled && mx >= x && mx < x + w && my >= y && my < y + ROW_H;
      float hv = this.st.ease(this.fx, id + "-h", over ? 1.0F : 0.0F, Ui.HOVER_MS);
      float act = this.st.ease(this.fx, id + "-on", on ? 1.0F : 0.0F, Ui.SLIDE_MS);
      if (this.st.vanilla()) {
         // ванильный CycleButton: «Имя: Вкл», подпись ужимается как у остальных
         this.st.labelButton(g, font, x, y, w, ROW_H, "", hv, enabled, alpha);
         this.fitted(g, font, label + ": " + UiStyle.onOff(on), x + w / 2.0F, y + (ROW_H - 8) / 2, w - 8, this.st.labelColor(hv, act, enabled), alpha);
      } else {
         this.st.button(g, x, y, w, ROW_H, hv, act, enabled, alpha);
         this.fitted(g, font, label, x + w / 2.0F, y + (ROW_H - 8) / 2, w - 8, this.st.labelColor(hv, act, enabled), alpha);
      }

      this.hits.add(new Hit(x, y, x + w, y + ROW_H, click, !enabled));
   }

   /** Переключатель со значком предмета слева (16×16, как в инвентаре) и подписью в оставшемся месте. */
   private void itemToggle(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, ItemStack icon, String label, boolean on, float alpha, Runnable click) {
      Font font = Minecraft.getInstance().font;
      boolean over = mx >= x && mx < x + w && my >= y && my < y + ROW_H;
      float hv = this.st.ease(this.fx, id + "-h", over ? 1.0F : 0.0F, Ui.HOVER_MS);
      float act = this.st.ease(this.fx, id + "-on", on ? 1.0F : 0.0F, Ui.SLIDE_MS);
      String text = this.st.vanilla() ? label + ": " + UiStyle.onOff(on) : label;
      if (this.st.vanilla()) {
         this.st.labelButton(g, font, x, y, w, ROW_H, "", hv, true, alpha);
      } else {
         this.st.button(g, x, y, w, ROW_H, hv, act, true, alpha);
      }

      int ix = x + 4;
      g.item(icon, ix, y + (ROW_H - 16) / 2);
      int textLeft = ix + 16 + 2;
      this.fitted(g, font, text, (textLeft + x + w - 4) / 2.0F, y + (ROW_H - 8) / 2, x + w - 4 - textLeft, this.st.labelColor(hv, act, true), alpha);
      this.hits.add(new Hit(x, y, x + w, y + ROW_H, click));
   }

   private void roundButton(GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, String glyph, float alpha, Runnable click) {
      boolean over = mx >= x && mx < x + 18 && my >= y && my < y + 18;
      float hv = this.st.ease(this.fx, id, over ? 1.0F : 0.0F, Ui.HOVER_MS);
      if (this.st.vanilla()) {
         this.st.labelButton(g, Minecraft.getInstance().font, x, y, 18, 18, glyph, hv, true, alpha);
      } else {
         this.st.chip(g, x, y, 18, 18, hv, hv, alpha);
         this.st.centered(g, Minecraft.getInstance().font, glyph, x + 9, y + 5, this.st.color(UiStyle.Role.TEXT), alpha);
      }

      this.hits.add(new Hit(x, y, x + 18, y + 18, () -> {
         this.editing = false;
         click.run();
      }));
   }

   private void segmented(
      GuiGraphicsExtractor g, int mx, int my, String id, int x, int y, int w, String[] options, int selected, float alpha, java.util.function.IntConsumer pick
   ) {
      Font font = Minecraft.getInstance().font;
      boolean van = this.st.vanilla();
      if (van) {
         // ванильные кнопки встык: выбранная — button_disabled с белой чертой
         int cw = w / options.length;
         for (int i = 0; i < options.length; i++) {
            int sx = x + i * cw;
            int sw = i == options.length - 1 ? x + w - sx : cw;
            boolean over = mx >= sx && mx < sx + sw && my >= y && my < y + ROW_H;
            this.st.selectedButton(g, font, sx, y, sw, ROW_H, options[i], over ? 1.0F : 0.0F, i == selected, true, alpha);
            int index = i;
            this.hits.add(new Hit(sx, y, sx + sw, y + ROW_H, () -> pick.accept(index)));
         }

         return;
      }

      this.st.card(g, x, y, w, ROW_H, alpha);
      float segW = (w - 4) / (float)options.length;
      float hx = this.st.spring(this.fx, id, x + 2 + selected * segW, 300.0F, 0.72F);
      this.st.markTile(g, hx, y + 2, segW, ROW_H - 4, alpha);
      for (int i = 0; i < options.length; i++) {
         int sx = (int)(x + 2 + i * segW);
         boolean over = mx >= sx && mx < sx + segW && my >= y && my < y + ROW_H;
         float hv = this.st.ease(this.fx, id + i, over && i != selected ? 1.0F : 0.0F, Ui.HOVER_MS);
         this.fitted(g, font, options[i], sx + segW / 2.0F, y + (ROW_H - 8) / 2, (int)segW - 6, this.st.labelColor(hv, i == selected ? 1.0F : 0.0F, true), alpha);
         int index = i;
         this.hits.add(new Hit(sx, y, (int)(sx + segW), y + ROW_H, () -> pick.accept(index)));
      }
   }
}
