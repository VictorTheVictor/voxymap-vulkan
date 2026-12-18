package dev.aell.voxymapaddon.client.map;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL45C;
import org.lwjgl.system.MemoryUtil;

public final class OreMaskTexture {
   public static final int TEXTURE_UNIT = 30;
   private static final int GRID = 256;
   private static int textureId = 0;
   private static boolean anyMarked = false;

   private OreMaskTexture() {
   }

   private static void ensureCreated() {
      if (textureId == 0) {
         textureId = dev.aell.voxymapaddon.client.compat.Gx.glCreateTextures(3553);
         dev.aell.voxymapaddon.client.compat.Gx.glTextureStorage2D(textureId, 1, 33321, 256, 256);
         dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(textureId, 10241, 9728);
         dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(textureId, 10240, 9728);
         dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(textureId, 10242, 33071);
         dev.aell.voxymapaddon.client.compat.Gx.glTextureParameteri(textureId, 10243, 33071);
         clearPixels();
      }
   }

   private static void clearPixels() {
      ByteBuffer zeros = MemoryUtil.memCalloc(65536);

      try {
         GlClientTextureUpload.redBytes(textureId, 0, 0, 256, 256, zeros);
      } finally {
         MemoryUtil.memFree(zeros);
      }
   }

   static void markOre(int modelId) {
      ensureCreated();
      int x = modelId & 0xFF;
      int y = modelId >> 8 & 0xFF;
      ByteBuffer one = MemoryUtil.memAlloc(1);

      try {
         one.put(0, (byte)-1).rewind();
         GlClientTextureUpload.redBytes(textureId, x, y, 1, 1, one);
      } finally {
         MemoryUtil.memFree(one);
      }

      anyMarked = true;
   }

   static void reset() {
      if (textureId != 0) {
         clearPixels();
      }

      anyMarked = false;
   }

   public static boolean hasAnyMarked() {
      return anyMarked;
   }

   public static int textureId() {
      ensureCreated();
      return textureId;
   }
}
