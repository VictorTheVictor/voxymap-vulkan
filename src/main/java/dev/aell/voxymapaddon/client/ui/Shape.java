package dev.aell.voxymapaddon.client.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Рисование форм интерфейса: скруглённые прямоугольники с углом-суперэллипсом (непрерывная кривизна, как у iOS).
 * Собственная растеризация с мягким краем (маска-текстура на форму) и «стекло» из подкраски, блика и тени.
 */
public final class Shape {
   public static final int KIND_PANEL = 0;
   public static final int KIND_CONTROL = 1;
   public static final int KIND_TOOLTIP = 2;

   /** Показатель суперэллипса собственной растеризации (2 — окружность; больше — «квадратнее» и плавнее). */
   private static final float N = 4.6F;

   private Shape() {
   }

   // ------------------------------------------------------------------ формы

   public static void fill(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int color) {
      if ((color >>> 24) == 0 || w <= 0 || h <= 0) {
         return;
      }

      r = Math.max(0.0F, Math.min(r, Math.min(w, h) / 2.0F));
      raster(g, x, y, w, h, r, 0.0F, color);
   }

   /** Обводка внутрь толщиной width (в пикселях интерфейса). */
   public static void stroke(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, float width, int color) {
      if ((color >>> 24) == 0 || w <= 0 || h <= 0) {
         return;
      }

      r = Math.max(0.0F, Math.min(r, Math.min(w, h) / 2.0F));
      raster(g, x, y, w, h, r, Math.max(1.0F, width), color);
   }

   public static void card(GuiGraphicsExtractor g, float x, float y, float w, float h, float r, int fill, int edge) {
      fill(g, x, y, w, h, r, fill);
      if ((edge >>> 24) != 0) {
         stroke(g, x, y, w, h, r, 1.0F, edge);
      }
   }

   /** Таблетка: радиус — полвысоты. */
   public static void pill(GuiGraphicsExtractor g, float x, float y, float w, float h, int color) {
      fill(g, x, y, w, h, h / 2.0F, color);
   }

   // ------------------------------------------------------------------ стекло

   /**
    * Стеклянная панель дизайн-канона Aell_: темное стекло, мягкая тень, светлая кромка 1 px и тонкий верхний блик.
    * tint — цвет подкраски с альфой, kind — KIND_*.
    */
   public static void glass(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int tint, int kind) {
      if (kind == KIND_PANEL) {
         fill(g, x, y + 2, w, h, r, Ui.withAlpha(0xFF000000, 0.35F));
      }

      fill(g, x, y, w, h, r, tint);
      stroke(g, x, y, w, h, r, 1.0F, Ui.withAlpha(Ui.EDGE, 0.85F));
      // верхняя кромка света 1 px
      fillRowShape(g, x + 1, y, Math.max(0, w - 2), insetAt(0, r) + 1.0F, Ui.withAlpha(0xFFFFFFFF, 0.18F));
   }

   private static void fillRowShape(GuiGraphicsExtractor g, int x, int y, int w, float inset, int color) {
      int left = x + Math.round(inset);
      int right = x + w - Math.round(inset);
      if (right > left) {
         g.fill(left, y, right, y + 1, color);
      }
   }

   // ------------------------------------------------------------------ собственная растеризация

   /** Сдвиг края внутрь в строке dy от верха (для радиуса r): суперэллипс. */
   private static float insetAt(float dy, float r) {
      if (r <= 0.0F || dy >= r) {
         return 0.0F;
      }

      float t = (r - (dy + 0.5F)) / r;
      float reach = (float)Math.pow(1.0 - Math.pow(Math.min(1.0F, t), N), 1.0 / N);
      return r - r * reach;
   }

   /** Куда растеризуются строки формы: прямо в интерфейс или в маску-текстуру. alpha — доля альфы цвета 0..1. */
   private interface Sink {
      void fill(int x0, int y0, int x1, int y1, float alpha);
   }

   private static final int MASK_LIMIT = 192;
   private static final int MASK_NEW_PER_FRAME = 12;
   private static final java.util.LinkedHashMap<Long, net.minecraft.resources.Identifier> MASKS = new java.util.LinkedHashMap<>(64, 0.75F, true);
   private static int masksMade;
   private static long maskFrame = -1L;
   private static int maskIds;

   /**
    * Скруглённая форма одним элементом интерфейса: маска (белая с альфой) растеризуется один раз на размер и радиус,
    * дальше рисуется с подкраской цветом. Раньше каждая форма — десятки строк-прямоугольников, а игра проверяет
    * элементы интерфейса попарно на наложение: на карте с панелями и кнопками это съедало до трёх четвертей кадра.
    */
   private static void raster(GuiGraphicsExtractor g, float xf, float yf, float wf, float hf, float r, float stroke, int color) {
      int x = Math.round(xf);
      int y = Math.round(yf);
      int w = Math.max(0, Math.round(xf + wf) - x);
      int h = Math.max(0, Math.round(yf + hf) - y);
      if (w <= 0 || h <= 0) {
         return;
      }

      int ir = Math.round(r);
      int s = stroke <= 0 ? 0 : Math.max(1, Math.round(stroke));
      if (ir > 0 && w <= 1024 && h <= 1024) {
         net.minecraft.resources.Identifier mask = mask(w, h, ir, s);
         if (mask != null) {
            g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, mask, x, y, 0.0F, 0.0F, w, h, w, h, color);
            return;
         }
      }

      rasterRows((x0, y0, x1, y1, alpha) -> g.fill(x0, y0, x1, y1, alpha >= 0.999F ? color : Ui.withAlpha(color, alpha)), x, y, w, h, ir, s);
   }

   private static net.minecraft.resources.Identifier mask(int w, int h, int ir, int s) {
      long key = (long)w << 40 | (long)h << 24 | (long)Math.min(ir, 0xFFF) << 8 | Math.min(s, 0xFF);
      net.minecraft.resources.Identifier id = MASKS.get(key);
      if (id != null) {
         return id;
      }

      // новые маски — не больше нескольких за кадр (у плавно меняющих размер форм иначе была бы текстура на кадр)
      long frame = net.minecraft.client.Minecraft.getInstance().getFrameTimeNs();
      if (frame != maskFrame) {
         maskFrame = frame;
         masksMade = 0;
      }

      if (masksMade >= MASK_NEW_PER_FRAME) {
         return null;
      }

      masksMade++;
      float[] alpha = new float[w * h];
      rasterRows((x0, y0, x1, y1, a) -> {
         for (int yy = Math.max(0, y0); yy < Math.min(h, y1); yy++) {
            for (int xx = Math.max(0, x0); xx < Math.min(w, x1); xx++) {
               alpha[yy * w + xx] = Math.max(alpha[yy * w + xx], a);
            }
         }
      }, 0, 0, w, h, ir, s);
      net.minecraft.client.renderer.texture.DynamicTexture texture = new net.minecraft.client.renderer.texture.DynamicTexture(() -> "VoxyMap shape", w, h, false);
      for (int yy = 0; yy < h; yy++) {
         for (int xx = 0; xx < w; xx++) {
            int a = Math.round(alpha[yy * w + xx] * 255.0F);
            texture.getPixels().setPixelABGR(xx, yy, a << 24 | 0xFFFFFF);
         }
      }

      texture.upload();
      id = net.minecraft.resources.Identifier.fromNamespaceAndPath("voxymapaddon", "shape/" + maskIds++);
      var textures = net.minecraft.client.Minecraft.getInstance().getTextureManager();
      textures.register(id, texture);
      MASKS.put(key, id);
      if (MASKS.size() > MASK_LIMIT) {
         var it = MASKS.entrySet().iterator();
         textures.release(it.next().getValue());
         it.remove();
      }

      return id;
   }

   /**
    * Растеризация построчно. s == 0 — заливка, иначе обводка толщиной s внутрь.
    * Крайние пиксели получают частичную альфу — мягкий край.
    */
   private static void rasterRows(Sink out, int x, int y, int w, int h, int ir, int s) {
      if (ir <= 0) {
         if (s <= 0) {
            out.fill(x, y, x + w, y + h, 1.0F);
         } else {
            out.fill(x, y, x + w, y + s, 1.0F);
            out.fill(x, y + h - s, x + w, y + h, 1.0F);
            out.fill(x, y + s, x + s, y + h - s, 1.0F);
            out.fill(x + w - s, y + s, x + w, y + h - s, 1.0F);
         }

         return;
      }

      if (s <= 0) {
         // середина без углов одной заливкой, углы — строками
         int mid0 = Math.min(ir, h / 2);
         int mid1 = h - mid0;
         if (mid1 > mid0) {
            out.fill(x, y + mid0, x + w, y + mid1, 1.0F);
         }

         for (int i = 0; i < mid0; i++) {
            spanRow(out, x, y + i, w, insetAt(i, ir));
            spanRow(out, x, y + h - 1 - i, w, insetAt(i, ir));
         }
      } else {
         float innerR = Math.max(0.0F, ir - s);
         int corner = Math.min(ir, h / 2);
         for (int row = 0; row < corner; row++) {
            for (int pass = 0; pass < 2; pass++) {
               int yy = pass == 0 ? y + row : y + h - 1 - row;
               float outer = insetAt(row, ir);
               if (row < s) {
                  spanRow(out, x, yy, w, outer);
               } else {
                  edgeRow(out, x, yy, w, outer, Math.max(outer + 1.0F, s + insetAt(row - s, innerR)));
               }
            }
         }

         if (h - 2 * corner > 0) {
            out.fill(x, y + corner, x + s, y + h - corner, 1.0F);
            out.fill(x + w - s, y + corner, x + w, y + h - corner, 1.0F);
         }
      }
   }

   /** Строка, залитая от левого до правого края со сдвигом inset и мягким крайним пикселем. */
   private static void spanRow(Sink out, int x, int y, int w, float inset) {
      int whole = (int)Math.ceil(inset);
      float partial = whole - inset;
      int l = x + whole;
      int rr = x + w - whole;
      if (rr > l) {
         out.fill(l, y, rr, y + 1, 1.0F);
      }

      if (partial > 0.04F && whole > 0) {
         out.fill(l - 1, y, l, y + 1, partial);
         out.fill(rr, y, rr + 1, y + 1, partial);
      }
   }

   /** Две боковые полосы строки обводки: от outer до inner с каждого края. */
   private static void edgeRow(Sink out, int x, int y, int w, float outer, float inner) {
      int o = (int)Math.ceil(outer);
      int i = Math.max(o + 1, (int)Math.round(inner));
      out.fill(x + o, y, x + i, y + 1, 1.0F);
      out.fill(x + w - i, y, x + w - o, y + 1, 1.0F);
      float partial = o - outer;
      if (partial > 0.04F && o > 0) {
         out.fill(x + o - 1, y, x + o, y + 1, partial);
         out.fill(x + w - o, y, x + w - o + 1, y + 1, partial);
      }
   }
}
