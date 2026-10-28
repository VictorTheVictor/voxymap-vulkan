package dev.aell.voxymapaddon.client.gui;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Извлекает характерный акцентный цвет игрока из палитры его головы скина (лицо + шлем).
 * Результат кэшируется по UUID игрока.
 */
public final class PlayerHeadPalette {
   private static final Map<UUID, Integer> ACCENT_CACHE = new ConcurrentHashMap<>();
   private static final Map<UUID, Integer> OUTLINE_CACHE = new ConcurrentHashMap<>();

   private PlayerHeadPalette() {
   }

   public static void clear() {
      ACCENT_CACHE.clear();
      OUTLINE_CACHE.clear();
   }

   /**
    * Возвращает акцентный цвет игрока на основе палитры головы его скина.
    */
   public static int playerAccent(Minecraft mc, UUID uuid, String name, boolean local) {
      if (uuid == null) {
         return fallbackColor(name, local);
      }

      Integer cached = ACCENT_CACHE.get(uuid);
      if (cached != null) {
         return cached;
      }

      int extracted = extractBodyColor(mc, uuid);
      if (extracted == 0) {
         extracted = extractSkinColor(mc, uuid);
      }
      if (extracted != 0) {
         ACCENT_CACHE.put(uuid, extracted);
         OUTLINE_CACHE.put(uuid, computeOutline(extracted));
         return extracted;
      }

      int fallback = fallbackColor(name, local);
      // скин ещё не загружен — запасной цвет не кэшируем, чтобы потом взять настоящий
      if (PlayerHeadIcon.resolveSkinTexture(mc, uuid) == null) {
         return fallback;
      }

      ACCENT_CACHE.put(uuid, fallback);
      OUTLINE_CACHE.put(uuid, computeOutline(fallback));
      return fallback;
   }

   /** Тонкая обводка головы: сам акцентный цвет игрока, непрозрачный. */
   public static int playerHeadOutline(Minecraft mc, UUID uuid, String name, boolean local) {
      return 0xFF000000 | (playerAccent(mc, uuid, name, local) & 0xFFFFFF);
   }

   public static int playerOutline(Minecraft mc, UUID uuid, String name, boolean local) {
      if (uuid != null) {
         Integer cached = OUTLINE_CACHE.get(uuid);
         if (cached != null) {
            return cached;
         }
      }
      int accent = playerAccent(mc, uuid, name, local);
      Integer outline = uuid == null ? null : OUTLINE_CACHE.get(uuid);
      return outline != null ? outline : computeOutline(accent);
   }

   /**
    * Главный цвет одежды: корпус, руки и ноги (с внешним слоем) 64x64 скина. Пиксели делятся на корзины по оттенку,
    * побеждает корзина с наибольшим весом (частота, насыщенность); серые и очень тёмные почти не считаются.
    * Если одежда безликая (всё серое) — 0, дальше сработает палитра головы.
    */
   private static int extractBodyColor(Minecraft mc, UUID uuid) {
      if (mc == null) {
         return 0;
      }

      Identifier skin = PlayerHeadIcon.resolveSkinTexture(mc, uuid);
      if (skin == null) {
         return 0;
      }

      AbstractTexture tex = mc.getTextureManager().getTexture(skin);
      if (!(tex instanceof DynamicTexture dyn)) {
         return 0;
      }

      NativeImage img = dyn.getPixels();
      if (img == null || img.getWidth() < 64 || img.getHeight() < 64) {
         return 0;
      }

      // области: торс, руки, ноги — база и внешний слой (x0, y0, x1, y1 исключая)
      int[][] areas = {
         {20, 20, 28, 32}, {20, 36, 28, 48}, {44, 20, 48, 32}, {44, 36, 48, 48},
         {36, 52, 40, 64}, {52, 52, 56, 64}, {4, 20, 8, 32}, {4, 36, 8, 48}, {20, 52, 24, 64}, {4, 52, 8, 64}
      };
      int buckets = 12;
      double[] weight = new double[buckets];
      double[] sr = new double[buckets];
      double[] sg = new double[buckets];
      double[] sb = new double[buckets];
      for (int[] a : areas) {
         for (int y = a[1]; y < a[3]; y++) {
            for (int x = a[0]; x < a[2]; x++) {
               int pixel = img.getPixel(x, y);
               if (((pixel >> 24) & 0xFF) < 48) {
                  continue;
               }

               int r = pixel & 0xFF;
               int g = (pixel >> 8) & 0xFF;
               int b = (pixel >> 16) & 0xFF;
               float[] hsb = rgbToHsb(r, g, b);
               if (hsb[2] < 0.18F || hsb[1] < 0.18F) {
                  continue;
               }

               int k = Math.min(buckets - 1, (int)(hsb[0] * buckets));
               double w = 0.5 + hsb[1] * 2.0;
               weight[k] += w;
               sr[k] += r * w;
               sg[k] += g * w;
               sb[k] += b * w;
            }
         }
      }

      int best = -1;
      for (int k = 0; k < buckets; k++) {
         if (weight[k] >= 6.0 && (best < 0 || weight[k] > weight[best])) {
            best = k;
         }
      }

      if (best < 0) {
         return 0;
      }

      float[] hsb = rgbToHsb((int)(sr[best] / weight[best]), (int)(sg[best] / weight[best]), (int)(sb[best] / weight[best]));
      return hsbToRgb(hsb[0], Math.max(0.45F, hsb[1]), Math.max(0.72F, hsb[2]));
   }

   private static int extractSkinColor(Minecraft mc, UUID uuid) {
      if (mc == null) {
         return 0;
      }

      Identifier skin = PlayerHeadIcon.resolveSkinTexture(mc, uuid);
      if (skin == null) {
         return 0;
      }

      AbstractTexture tex = mc.getTextureManager().getTexture(skin);
      if (!(tex instanceof DynamicTexture dyn)) {
         return 0;
      }

      NativeImage img = dyn.getPixels();
      if (img == null || img.getWidth() < 16 || img.getHeight() < 16) {
         return 0;
      }

      double sumR = 0.0;
      double sumG = 0.0;
      double sumB = 0.0;
      double totalWeight = 0.0;

      // Анализируем 8x8 область лица (8..15, 8..15) и 8x8 область внешнего слоя головы (40..47, 8..15)
      for (int y = 8; y < 16; y++) {
         for (int x = 8; x < 16; x++) {
            int hatX = x + 32;
            int pixel = 0;
            boolean hasHat = false;

            if (hatX < img.getWidth() && y < img.getHeight()) {
               int hatPix = img.getPixel(hatX, y);
               int alpha = (hatPix >> 24) & 0xFF;
               if (alpha > 48) {
                  pixel = hatPix;
                  hasHat = true;
               }
            }

            if (!hasHat) {
               pixel = img.getPixel(x, y);
            }

            int a = (pixel >> 24) & 0xFF;
            if (a < 32) {
               continue;
            }

            // В NativeImage цвет хранится как ABGR
            int r = pixel & 0xFF;
            int g = (pixel >> 8) & 0xFF;
            int b = (pixel >> 16) & 0xFF;

            float[] hsb = rgbToHsb(r, g, b);
            float hue = hsb[0];
            float sat = hsb[1];
            float bri = hsb[2];

            // Исключаем слишком тёмные/грязные или слишком блеклые шумы
            if (bri < 0.12F) {
               continue;
            }

            // Насыщенные цвета (волосы, шапки, наушники, акценты) получают больший вес
            float weight = 1.0F + sat * 3.5F + (hasHat ? 1.5F : 0.0F);

            sumR += r * weight;
            sumG += g * weight;
            sumB += b * weight;
            totalWeight += weight;
         }
      }

      if (totalWeight < 1.0) {
         return 0;
      }

      int avgR = (int)Math.round(sumR / totalWeight);
      int avgG = (int)Math.round(sumG / totalWeight);
      int avgB = (int)Math.round(sumB / totalWeight);

      // Корректируем итоговый цвет: делаем его читаемым и контрастным на карте
      float[] hsb = rgbToHsb(avgR, avgG, avgB);
      // Если цвет слишком бледный, добавляем немного насыщенности для различимости
      float sat = Math.max(0.35F, Math.min(1.0F, hsb[1] * 1.25F));
      // Обеспечиваем достаточную яркость
      float bri = Math.max(0.65F, Math.min(1.0F, hsb[2]));

      return hsbToRgb(hsb[0], sat, bri);
   }

   private static int computeOutline(int rgb) {
      int r = ((rgb >> 16) & 0xFF) / 4;
      int g = ((rgb >> 8) & 0xFF) / 4;
      int b = (rgb & 0xFF) / 4;
      return 0xEE000000 | (r << 16) | (g << 8) | b;
   }

   private static int fallbackColor(String name, boolean local) {
      if (local) {
         return 0xFF388BFD;
      }
      if (name == null || name.isEmpty()) {
         return 0xFFF59E0B;
      }
      int hash = Math.abs(name.hashCode());
      float hue = (hash % 360) / 360.0F;
      return hsbToRgb(hue, 0.75F, 0.90F);
   }

   private static float[] rgbToHsb(int r, int g, int b) {
      float rf = r / 255.0F;
      float gf = g / 255.0F;
      float bf = b / 255.0F;
      float max = Math.max(rf, Math.max(gf, bf));
      float min = Math.min(rf, Math.min(gf, bf));
      float delta = max - min;
      float s = max == 0.0F ? 0.0F : delta / max;
      float h = 0.0F;
      if (delta != 0.0F) {
         if (max == rf) {
            h = (gf - bf) / delta + (gf < bf ? 6.0F : 0.0F);
         } else if (max == gf) {
            h = (bf - rf) / delta + 2.0F;
         } else {
            h = (rf - gf) / delta + 4.0F;
         }
         h /= 6.0F;
      }
      return new float[]{h, s, max};
   }

   private static int hsbToRgb(float h, float s, float b) {
      int r = 0, g = 0, bl = 0;
      if (s == 0.0F) {
         r = g = bl = (int)(b * 255.0F + 0.5F);
      } else {
         float h6 = (h - (float)Math.floor(h)) * 6.0F;
         float f = h6 - (float)Math.floor(h6);
         float p = b * (1.0F - s);
         float q = b * (1.0F - s * f);
         float t = b * (1.0F - (s * (1.0F - f)));
         switch ((int)h6) {
            case 0 -> { r = (int)(b * 255.0F + 0.5F); g = (int)(t * 255.0F + 0.5F); bl = (int)(p * 255.0F + 0.5F); }
            case 1 -> { r = (int)(q * 255.0F + 0.5F); g = (int)(b * 255.0F + 0.5F); bl = (int)(p * 255.0F + 0.5F); }
            case 2 -> { r = (int)(p * 255.0F + 0.5F); g = (int)(b * 255.0F + 0.5F); bl = (int)(t * 255.0F + 0.5F); }
            case 3 -> { r = (int)(p * 255.0F + 0.5F); g = (int)(q * 255.0F + 0.5F); bl = (int)(b * 255.0F + 0.5F); }
            case 4 -> { r = (int)(t * 255.0F + 0.5F); g = (int)(p * 255.0F + 0.5F); bl = (int)(b * 255.0F + 0.5F); }
            case 5 -> { r = (int)(b * 255.0F + 0.5F); g = (int)(p * 255.0F + 0.5F); bl = (int)(q * 255.0F + 0.5F); }
         }
      }
      return 0xFF000000 | (r << 16) | (g << 8) | bl;
   }
}
