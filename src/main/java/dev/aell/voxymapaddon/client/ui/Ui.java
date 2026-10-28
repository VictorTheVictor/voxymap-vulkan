package dev.aell.voxymapaddon.client.ui;

/**
 * Палитра и размеры экранов VoxyMap Bobby по дизайн-коду Aell_: тёмное стекло, суперэллипсы, цветные акценты групп.
 * Цвета граней акцентов — канонические тройки бренда (верх, левая, правая), свет слева.
 */
public final class Ui {
   private Ui() {
   }

   // Поверхности
   public static final int DIM = 0xB0000000;
   public static final int PANEL = 0xF0121215;
   public static final int PANEL_GLASS = 0xDC121215;
   public static final int CHROME = 0xF01A1A20;
   public static final int PANEL_DEEP = 0xF40D0D10;
   public static final int ROW = 0x10FFFFFF;
   public static final int ROW_HOVER = 0x14FFFFFF;
   public static final int ROW_FOCUS = 0x22FFFFFF;
   public static final int DIVIDER = 0x24FFFFFF;
   public static final int EDGE = 0x40FFFFFF;
   public static final int RIM = 0x66FFFFFF;
   public static final int DEEP = 0x40000000;
   public static final int TRACK = 0x18FFFFFF;
   public static final int THUMB = 0x50FFFFFF;
   public static final int PANEL_EDGE = 0x40FFFFFF;
   public static final int ROW_DEEP = 0x40000000;

   // Текст
   public static final int TEXT = 0xFFE8E8EC;
   public static final int TEXT_2 = 0xFF9A9AA6;
   public static final int TEXT_3 = 0xFF787885;
   public static final int TEXT_OFF = 0xFF55555F;

   // Смысл
   public static final int OFF = 0xFF6E6E7A;
   public static final int DANGER = 0xFFE05B4A;
   public static final int WARN = 0xFFE0902E;

   // Акценты дизайн-кода семейства
   public static final int ACCENT = 0xFF4FA3FF;
   public static final int ON = 0xFF57C97A;
   public static final int CHANGED = 0xFFE0B341;
   public static final int GOLD = 0xFFE0B341;
   public static final int FOREIGN = 0xFF9B7FE0;
   public static final int SELECT_FILL = 0x387AA8F5;
   public static final int SELECT_EDGE = 0x8C7AA8F5;

   // Радиусы (GUI-пиксели до масштаба; углы — суперэллипс)
   public static final int R_PANEL = 6;
   public static final int R_CARD = 4;
   public static final int R_CTRL = 3;
   public static final int R_CHIP = 4;
   public static final int R_ROW = 3;
   public static final int R_PILL = 6;
   public static final int BORDER = 1;

   // Время анимаций, мс
   public static final float HOVER_MS = 110.0F;
   public static final float TOGGLE_MS = 130.0F;
   public static final float SLIDE_MS = 260.0F;
   public static final float OPEN_MS = 320.0F;
   public static final float FADE_MS = 200.0F;

   /** Акцент группы: верхняя, левая и правая грани канонической тройки. */
   public record Accent(int top, int left, int right) {
      public int main() {
         return this.left;
      }

      public int soft(float alpha) {
         return withAlpha(this.left, alpha);
      }
   }

   public static final Accent MOD = new Accent(0xFF8AC4FF, 0xFF4FA3FF, 0xFF2F7DD6);
   public static final Accent PURPLE = new Accent(0xFFA78BFA, 0xFF8B5BF7, 0xFF6D28D9);
   public static final Accent BLUE = new Accent(0xFF7AB6FF, 0xFF3B82F6, 0xFF1D4ED8);
   public static final Accent RED = new Accent(0xFFFF8A80, 0xFFEF4444, 0xFFC62828);
   public static final Accent AMBER = new Accent(0xFFFFC36B, 0xFFE39B33, 0xFFB17414);
   public static final Accent GREEN = new Accent(0xFF4ADE80, 0xFF22C55E, 0xFF16A34A);
   public static final Accent CYAN = new Accent(0xFF67E8F9, 0xFF22D3EE, 0xFF0E7490);
   public static final Accent PINK_SHAPES = new Accent(0xFFF9A8D4, 0xFFEC4899, 0xFFBE185D);
   public static final Accent GRAY = new Accent(0xFFB4B4C0, 0xFF8A8A98, 0xFF5E5E6C);

   public static int withAlpha(int argb, float alpha) {
      int a = Math.round((argb >>> 24) * Math.max(0.0F, Math.min(1.0F, alpha)));
      return a << 24 | argb & 0xFFFFFF;
   }

   public static int mix(int from, int to, float t) {
      t = Math.max(0.0F, Math.min(1.0F, t));
      int a = Math.round((from >>> 24) + ((to >>> 24) - (from >>> 24)) * t);
      int r = Math.round((from >> 16 & 0xFF) + ((to >> 16 & 0xFF) - (from >> 16 & 0xFF)) * t);
      int g = Math.round((from >> 8 & 0xFF) + ((to >> 8 & 0xFF) - (from >> 8 & 0xFF)) * t);
      int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
      return a << 24 | r << 16 | g << 8 | b;
   }

   public static int darken(int argb, float k) {
      int r = Math.round((argb >> 16 & 0xFF) * (1.0F - k));
      int g = Math.round((argb >> 8 & 0xFF) * (1.0F - k));
      int b = Math.round((argb & 0xFF) * (1.0F - k));
      return argb & 0xFF000000 | r << 16 | g << 8 | b;
   }

   public static int lighten(int argb, float k) {
      int r = Math.round((argb >> 16 & 0xFF) + (255 - (argb >> 16 & 0xFF)) * k);
      int g = Math.round((argb >> 8 & 0xFF) + (255 - (argb >> 8 & 0xFF)) * k);
      int b = Math.round((argb & 0xFF) + (255 - (argb & 0xFF)) * k);
      return argb & 0xFF000000 | r << 16 | g << 8 | b;
   }
}
