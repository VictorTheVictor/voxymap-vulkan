package dev.aell.voxymapaddon.client.map;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL45C;

final class GlClientTextureUpload {
   /** GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_PIXELS, GL_UNPACK_ALIGNMENT. */
   private static final int[] UNPACK_PARAMETERS = new int[]{3314, 3316, 3315, 3317};
   private static final int[] TIGHT_UNPACK_VALUES = new int[]{0, 0, 0, 1};

   private GlClientTextureUpload() {
   }

   /** Загрузка одноканальных байт в текстуру из памяти клиента; чужие настройки распаковки на время сбрасываются. */
   static void redBytes(int texture, int x, int y, int width, int height, ByteBuffer pixels) {
      int previousBuffer = beginClientMemoryUpload();
      int[] previousUnpack = new int[UNPACK_PARAMETERS.length];
      try {
         // другой мод мог оставить строку/смещение/выравнивание — без сброса загрузка искажается
         for (int i = 0; i < UNPACK_PARAMETERS.length; i++) {
            previousUnpack[i] = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(UNPACK_PARAMETERS[i]);
            dev.aell.voxymapaddon.client.compat.Gx.glPixelStorei(UNPACK_PARAMETERS[i], TIGHT_UNPACK_VALUES[i]);
         }

         dev.aell.voxymapaddon.client.compat.Gx.glTextureSubImage2D(texture, 0, x, y, width, height, 6403, 5121, pixels);
      } finally {
         for (int i = 0; i < UNPACK_PARAMETERS.length; i++) {
            dev.aell.voxymapaddon.client.compat.Gx.glPixelStorei(UNPACK_PARAMETERS[i], previousUnpack[i]);
         }

         restorePixelUnpackBuffer(previousBuffer);
      }
   }

   private static int beginClientMemoryUpload() {
      int previous = dev.aell.voxymapaddon.client.compat.Gx.glGetInteger(35055);
      if (previous != 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glBindBuffer(35052, 0);
      }

      return previous;
   }

   private static void restorePixelUnpackBuffer(int previous) {
      if (previous != 0) {
         dev.aell.voxymapaddon.client.compat.Gx.glBindBuffer(35052, previous);
      }
   }
}
