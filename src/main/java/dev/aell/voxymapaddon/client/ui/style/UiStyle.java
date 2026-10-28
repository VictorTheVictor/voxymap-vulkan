package dev.aell.voxymapaddon.client.ui.style;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Оформление интерфейса: набор примитивов рисования в двух дизайнах (Aell и ванильный).
 * Виджет считает состояние (наведение, включённость — числа 0..1, анимацию ведёт он сам) и просит стиль нарисовать.
 * Везде alpha — общая прозрачность панели. Размеры в пикселях интерфейса, цвета — ARGB.
 */
public interface UiStyle {
   /** Роли цвета текста и меток; цвет роли берётся через {@link #color(Role)}. */
   enum Role {
      TEXT,
      MUTED,
      FAINT,
      DISABLED,
      ACCENT,
      ON,
      CHANGED,
      DANGER
   }

   /** Размер дорожки переключателя. */
   int TOGGLE_W = 28;
   int TOGGLE_H = 12;

   int color(Role role);

   /** Цвет подписи кнопки/вкладки: hover и active (0..1) подсвечивают, disabled гасит. */
   int labelColor(float hover, float active, boolean enabled);

   /** Рисует текст стилем (Aell — как в панелях, ванильный — белый с тенью). color — готовый ARGB. */
   void text(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color, float alpha);

   /** То же, но готовым Component (курсив у изменённых строк и т. п.). */
   void text(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int color, float alpha);

   /** Текст по центру cx. */
   default void centered(GuiGraphicsExtractor g, Font font, String text, int cx, int y, int color, float alpha) {
      this.text(g, font, text, cx - font.width(text) / 2, y, color, alpha);
   }

   // ------------------------------------------------------------------ поверхности

   /** Тело панели: плоская заливка. */
   void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Тонкая вертикальная кромка панели высотой h (на стороне, прилегающей к карте). */
   void panelEdge(GuiGraphicsExtractor g, int x, int y, int h, float alpha);

   /** Шапка или подвал панели. */
   void bar(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Карточка: плашка внутри панели или отдельная группа контролов. */
   void card(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Разделитель шириной w, толщиной 1 (ванильный — 2). */
   void divider(GuiGraphicsExtractor g, int x, int y, int w, float alpha);

   // ------------------------------------------------------------------ кнопки и переключатели

   /** Кнопка: hover 0..1, active — «выбрана/включена» 0..1. */
   void button(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float active, boolean enabled, float alpha);

   /** Переключатель размером TOGGLE_W × TOGGLE_H; on 0..1 — положение (анимированное). */
   void toggle(GuiGraphicsExtractor g, int x, int y, float on, float hover, boolean enabled, float alpha);

   /** Фон сегментированного выбора (рамка, внутри которой едет метка). */
   void segmentedBack(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Метка выбранного сегмента; x дробный — она едет пружиной. accent — цвет значения. */
   void segmentedMark(GuiGraphicsExtractor g, float x, int y, float w, int h, int accent, float alpha);

   /** Чип («Авто» и подобные): on 0..1. */
   void chip(GuiGraphicsExtractor g, int x, int y, int w, int h, float on, float hover, float alpha);

   // ------------------------------------------------------------------ поля и ползунки

   /** Поле ввода: focus 0..1 (фокус или наведение). */
   void field(GuiGraphicsExtractor g, int x, int y, int w, int h, float focus, float alpha);

   /** Отступ дорожки ползунка от края плашки (для расчёта попаданий мышью). */
   int sliderInset();

   /** Ширина ручки ползунка. */
   int sliderHandleW();

   /** Дорожка и ручка ползунка в области x..x+w; k — значение 0..1. Плашку под ним рисует card(). */
   void slider(GuiGraphicsExtractor g, int x, int y, int w, int h, float k, float hover, float alpha);

   // ------------------------------------------------------------------ строки, вкладки, прокрутка

   /** Подсветка строки при наведении. */
   void rowHover(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float alpha);

   /** Выбранная строка списка. */
   void rowSelected(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Полоска «значение изменено» слева от строки. */
   void changedBar(GuiGraphicsExtractor g, int x, int y, int h, float alpha);

   /** Точка-метка «в группе есть изменения» 3×3. */
   void changedMark(GuiGraphicsExtractor g, int x, int y, float alpha);

   /** Вкладка в ряду: pad — отступ текста от краёв, selected и hover 0..1. */
   void tab(GuiGraphicsExtractor g, int x, int y, int w, int h, int pad, float selected, float hover, float alpha);

   /** Пункт левого столбца категорий. */
   void categoryItem(GuiGraphicsExtractor g, int x, int y, int w, int h, float selected, float hover, float alpha);

   /** Ширина полосы прокрутки. */
   int scrollbarWidth();

   /** Полоса прокрутки в колонке x, дорожка y0..y1, бегунок thumbY..thumbY+thumbH. */
   void scrollbar(GuiGraphicsExtractor g, int x, int y0, int y1, int thumbY, int thumbH, float alpha);

   // ------------------------------------------------------------------ мелочи

   /** Клавиша-«кепка» с подписью клавиши; возвращает занятую ширину. */
   int keyCap(GuiGraphicsExtractor g, Font font, String key, int x, int y, float alpha);

   /** Коробка подсказки; текст рисует вызывающий поверх. */
   void tooltip(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   // ------------------------------------------------------------------ колонка режимов и мелкие кнопки

   /** Метка выбранной половины в переключателе режимов (3D/2D, поверхность/пещеры); x дробный — едет пружиной. */
   void markTile(GuiGraphicsExtractor g, float x, int y, float w, int h, float alpha);

   /** Подсветка плитки акцентом поверх card(): k 0..1 (высота пещер только что изменилась). */
   void highlight(GuiGraphicsExtractor g, int x, int y, int w, int h, float k, float alpha);

   /** Золотистый контур плитки (режим пещер). */
   void goldOutline(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Маленькая кнопка внутри поля (шаг ±, стрелки, сброс); idle — рисовать и без наведения (ванильный вид). */
   void miniButton(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover, float press, boolean idle, float alpha);

   /** Плашка состояния, окрашенная цветом color (статус синхронизации и т. п.). */
   void statusBack(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, float alpha);

   // ================================================================== ванильный дизайн: общие помощники

   /** true — включён ванильный дизайн. */
   boolean vanilla();

   /** Длительность анимации: Aell — как есть, ванильный — 0 (ванили анимаций нет). Для Fx используйте {@link #ease}/{@link #spring}. */
   default float animMs(float aellMs) {
      return this.vanilla() ? 0.0F : aellMs;
   }

   /** Fx.ease с учётом дизайна: в ванильном сразу возвращает target. */
   default float ease(dev.aell.voxymapaddon.client.ui.Fx fx, Object key, float target, float aellMs) {
      return this.vanilla() ? target : fx.ease(key, target, aellMs);
   }

   /** Fx.spring с учётом дизайна: в ванильном сразу возвращает target. */
   default float spring(dev.aell.voxymapaddon.client.ui.Fx fx, Object key, float target, float responseMs, float damping) {
      return this.vanilla() ? target : fx.spring(key, target, responseMs, damping);
   }

   /** Щелчок активации контрола (Aell — тишина, ванильный — UI_BUTTON_CLICK). Не звать на перетаскивание карты и наведение. */
   void click();

   /** Конец перетаскивания ползунка (отпускание мыши) или шаг колесом/стрелкой; то же, что click(). */
   default void sliderReleased() {
      this.click();
   }

   /** Подпись «Вкл»/«Выкл» ванильным текстом (CommonComponents.OPTION_ON/OFF, зависит от языка). */
   static String onOff(boolean on) {
      return (on ? net.minecraft.network.chat.CommonComponents.OPTION_ON : net.minecraft.network.chat.CommonComponents.OPTION_OFF).getString();
   }

   // ================================================================== большие панели и всплывающие карточки

   /**
    * Тело большой панели (боковая настройка, экран Mod Menu, список фигур/меток, полноэкранные списки).
    * Aell — panel(); ванильный — тайловый внутримировой фон inworld_menu_list_background (alpha не применяется).
    */
   void bigPanel(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Полоска-разделитель под шапкой: Aell — divider(); ванильный — INWORLD_HEADER_SEPARATOR (высота 2, тайлом по ширине). y — верх полоски. */
   void headerSeparator(GuiGraphicsExtractor g, int x, int y, int w, float alpha);

   /** Полоска-разделитель над подвалом: Aell — divider(); ванильный — INWORLD_FOOTER_SEPARATOR (высота 2). y — верх полоски. */
   void footerSeparator(GuiGraphicsExtractor g, int x, int y, int w, float alpha);

   /**
    * Плавающая карточка/попап (инфо-карточка, список игроков, выпадающие списки, контекстное меню, подсказки, форма метки,
    * карточка маршрута). Внешняя рамка ровно x,y,w,h.
    * Aell — как MapScreen.drawGlassPanel: Shape.fill PANEL + stroke EDGE, радиус min(R_CARD, min(w,h)/2).
    * Ванильный — фон и рамка подсказки (TooltipRenderUtil), видимая рамка вписана в x,y,w,h (alpha не применяется).
    */
   void popup(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /** Инфо-карточка слева сверху: то же, что popup(). */
   default void infoCard(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha) {
      this.popup(g, x, y, w, h, alpha);
   }

   // ================================================================== подписи на карте и миникарта

   /**
    * Подпись на карте/в мире (имена меток, игроков, дистанции). x,y — левый верх текста (высота 8).
    * Aell — плашка fill(x-2,y-1,x+w+2,y+8, 0x990D0E14-подобный -1727854316) и текст без тени, как в MinimapRenderer;
    * ванильный — плашка options.getBackgroundColor(0.25F), белый/заданный текст без тени, без скруглений.
    * textColor ARGB; alpha множит и плашку, и текст.
    */
   void nameplate(GuiGraphicsExtractor g, Font font, String text, int x, int y, int textColor, float alpha);

   /** Ширина подписи вместе с плашкой (текст + 4). */
   default int nameplateWidth(Font font, String text) {
      return font.width(text) + 4;
   }

   /**
    * Коробка под инфо-строками миникарты. Aell — Shape.fill PANEL + stroke EDGE (R_CARD), как drawInfoBar;
    * ванильный — ничего (у каждой строки своя плашка, см. infoLine).
    */
   void infoBox(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   /**
    * Строка инфо миникарты, центр по cx, y — верх текста. Aell — centeredText (как сейчас);
    * ванильный — F3-стиль: плашка 0x90505050 по размеру текста (x-1..x+w+1, y-1..y+9), белый текст без тени.
    */
   void infoLine(GuiGraphicsExtractor g, Font font, Component text, int cx, int y, int color, float alpha);

   /**
    * Фон квадратной миникарты; внешний прямоугольник x,y,w,h = экран карты +2 px с каждой стороны (как drawBackground).
    * Aell — Shape.fill R_CARD цветом color; ванильный — фон подсказки (рамка рисуется им же, minimapFrame — пусто),
    * видимая рамка охватывает карту с зазором ~4 px. Рисовать ДО карты. Круглую миникарту стили не трогают:
    * для circle вызывающий оставляет прежний код.
    */
   void minimapBack(GuiGraphicsExtractor g, int x, int y, int w, int h, int color, float alpha);

   /** Рамка квадратной миникарты поверх карты. Aell — Shape.stroke R_CARD EDGE; ванильный — ничего (рамка в minimapBack). */
   void minimapFrame(GuiGraphicsExtractor g, int x, int y, int w, int h, float alpha);

   // ================================================================== плитки и кнопки

   /**
    * Кнопка-плитка со значком (тулбар, 3D/2D, слои, зум +/-, компас, кнопка объектов/измерений).
    * Aell — button(hover, active, enabled) + значок цветом labelColor; ванильный — спрайт button/_highlighted/_disabled
    * (hover или active — подсвеченный), значок белый (серый, если выключена). Значок по центру.
    */
   void iconButton(GuiGraphicsExtractor g, int x, int y, int w, int h, Icons icon, float hover, float active, boolean enabled, float alpha);

   /**
    * Кнопка с текстом по центру. Aell — button() + подпись цветом labelColor; ванильный — спрайт + белый текст с тенью.
    */
   void labelButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hover, boolean enabled, float alpha);

   /**
    * Выбранный/невыбранный вариант (вкладка, категория, чип, сегмент, режим) с подписью по центру.
    * Aell — button(hover, selected) + подпись; ванильный — selected: спрайт button_disabled, белый текст и белая линия 1 px
    * под подписью; иначе обычная кнопка.
    */
   void selectedButton(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, float hover, boolean selected, boolean enabled, float alpha);

   /**
    * Плитка вкл/выкл (Слои, Фокус, Чанки). Подпись «Имя: Вкл/Выкл».
    * Aell — button(hover, on?1:0) + подпись «Имя» по центру (без «: Вкл»); ванильный — обычная кнопка (CycleButton) с «Имя: Вкл».
    */
   void cycleTile(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, boolean on, float hover, boolean enabled, float alpha);

   /** Размер переключателя в строке настроек: Aell 28×12, ванильный 40×14. */
   int toggleWidth();

   int toggleHeight();

   /**
    * Переключатель строки настроек размером toggleWidth()×toggleHeight(). Aell — toggle(); ванильный — кнопка CycleButton
    * с текстом «Вкл»/«Выкл» (OPTION_ON/OFF, белый). on 0..1 (в ванильном >0.5 — вкл).
    */
   void toggleControl(GuiGraphicsExtractor g, Font font, int x, int y, float on, float hover, boolean enabled, float alpha);

   /**
    * Ползунок с подписью значения по центру (ванильный AbstractSliderButton). Aell — slider() без текста (подпись рисует
    * вызывающий, как сейчас); ванильный — дорожка + ручка 8 px + value по центру белым с тенью. Плашку card() под ним
    * в ванильном рисовать не нужно.
    */
   void sliderWithValue(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, float k, float hover, String value, float alpha);

   /** Сама ли ванильная подложка заменяет card() под ползунком: true — card() под sliderWithValue не рисовать. */
   default boolean sliderNeedsNoCard() {
      return this.vanilla();
   }
}
