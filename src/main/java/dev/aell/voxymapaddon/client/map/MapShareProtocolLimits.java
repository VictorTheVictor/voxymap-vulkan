package dev.aell.voxymapaddon.client.map;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

final class MapShareProtocolLimits {
   static final int MAX_MAPPING_ROWS = 65536;
   static final int MAX_MAPPING_ROW_BYTES = 1048576;
   static final long MAX_MAPPING_BYTES = 67108864L;
   static final int MAX_CHUNK_SECTIONS = 2000000;
   static final int MAX_ABS_SECTION_XZ = 2000000;
   static final int MAX_ABS_SECTION_Y = 131072;
   static final long MAX_DECOMPRESSED_BYTES = 75161927680L;
   static final long MAX_ESTIMATED_BYTES = 1099511627776L;

   private MapShareProtocolLimits() {
   }

   static int mappingCount(int value) throws IOException {
      if (value >= 0 && value <= 65536) {
         return value;
      } else {
         throw new IOException("Invalid map-share mapping row count: " + value);
      }
   }

   static int mappingRowLength(int value, long accumulatedBytes) throws IOException {
      if (value >= 0 && value <= 1048576 && accumulatedBytes + value <= 67108864L) {
         return value;
      } else {
         throw new IOException("Invalid map-share mapping row length: " + value);
      }
   }

   static int declaredSectionCount(int value) throws IOException {
      if (value >= 0 && value <= 2000000) {
         return value;
      } else {
         throw new IOException("Invalid map-share section count: " + value);
      }
   }

   static long estimatedBytes(String value) throws IOException {
      try {
         return estimatedBytes(Long.parseLong(value));
      } catch (NumberFormatException var2) {
         throw new IOException("Invalid map-share size estimate", var2);
      }
   }

   static long estimatedBytes(long value) throws IOException {
      if (value >= 0L && value <= 1099511627776L) {
         return value;
      } else {
         throw new IOException("Invalid map-share size estimate: " + value);
      }
   }

   static void sectionIndex(int index, int declaredCount) throws IOException {
      if (index >= 2000000 || declaredCount > 0 && index >= declaredCount) {
         throw new IOException("Map-share stream contains more sections than declared or allowed");
      }
   }

   static void coordinates(int x, int y, int z) throws IOException {
      if (Math.abs((long)x) > 2000000L || Math.abs((long)z) > 2000000L || Math.abs((long)y) > 131072L) {
         throw new IOException("Map-share section coordinates are outside supported bounds");
      }
   }

   static InputStream limitDecompressed(InputStream input) {
      return limitDecompressed(input, 75161927680L);
   }

   static InputStream limitDecompressed(InputStream input, long limit) {
      return new MapShareProtocolLimits.LimitedInputStream(input, limit);
   }

   private static final class LimitedInputStream extends FilterInputStream {
      private final long limit;
      private long consumed;

      private LimitedInputStream(InputStream input, long limit) {
         super(input);
         this.limit = limit;
      }

      @Override
      public int read() throws IOException {
         int value = super.read();
         if (value >= 0) {
            this.add(1);
         }

         return value;
      }

      @Override
      public int read(byte[] bytes, int offset, int length) throws IOException {
         int read = super.read(bytes, offset, length);
         if (read > 0) {
            this.add(read);
         }

         return read;
      }

      private void add(int bytes) throws IOException {
         this.consumed += bytes;
         if (this.consumed > this.limit) {
            throw new IOException("Map-share payload exceeds the decompressed size limit");
         }
      }
   }
}
