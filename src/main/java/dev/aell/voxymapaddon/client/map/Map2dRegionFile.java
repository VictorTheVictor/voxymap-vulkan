package dev.aell.voxymapaddon.client.map;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/**
 * Файл региона Anvil из кэша Bobby (r.X.Z.mca): заголовок из 1024 смещений читается сразу, чанки — по запросу
 * (у соседних регионов нужны только краевые). Bobby может в это время дописывать файл: битый или недописанный
 * чанк просто пропускается и подтянется при следующем расчёте.
 */
final class Map2dRegionFile implements AutoCloseable {
   private final FileChannel channel;
   private final byte[] header = new byte[4096];
   private final long size;

   private Map2dRegionFile(FileChannel channel) throws IOException {
      this.channel = channel;
      this.size = channel.size();
      ByteBuffer buf = ByteBuffer.wrap(this.header);
      while (buf.hasRemaining() && channel.read(buf, buf.position()) > 0) {
      }
   }

   static Map2dRegionFile open(Path file) throws IOException {
      return new Map2dRegionFile(FileChannel.open(file, StandardOpenOption.READ));
   }

   private int offset(int i) {
      return (this.header[i * 4] & 0xFF) << 16 | (this.header[i * 4 + 1] & 0xFF) << 8 | this.header[i * 4 + 2] & 0xFF;
   }

   /** Есть ли чанк с локальным индексом i = x + z·32. */
   boolean has(int i) {
      return this.size >= 8192 && this.offset(i) != 0 && (this.header[i * 4 + 3] & 0xFF) != 0;
   }

   /** NBT чанка или null, если его нет или он битый. */
   CompoundTag read(int i) {
      if (!this.has(i)) {
         return null;
      }

      try {
         long p = this.offset(i) * 4096L;
         int sectors = this.header[i * 4 + 3] & 0xFF;
         int want = (int)Math.min(sectors * 4096L, this.size - p);
         if (want < 5) {
            return null;
         }

         byte[] data = new byte[want];
         ByteBuffer buf = ByteBuffer.wrap(data);
         while (buf.hasRemaining()) {
            int n = this.channel.read(buf, p + buf.position());
            if (n <= 0) {
               break;
            }
         }

         int len = (data[0] & 0xFF) << 24 | (data[1] & 0xFF) << 16 | (data[2] & 0xFF) << 8 | data[3] & 0xFF;
         int comp = data[4];
         if (len <= 1 || 4 + len > buf.position()) {
            return null;
         }

         InputStream raw = new ByteArrayInputStream(data, 5, len - 1);
         InputStream in = switch (comp) {
            case 1 -> new GZIPInputStream(raw);
            case 2 -> new InflaterInputStream(raw);
            case 3 -> raw;
            default -> null;
         };
         if (in == null) {
            return null;
         }

         try (DataInputStream din = new DataInputStream(new java.io.BufferedInputStream(in, 16384))) {
            return NbtIo.read(din, NbtAccounter.create(64L << 20));
         }
      } catch (Exception e) {
         return null;
      }
   }

   @Override
   public void close() {
      try {
         this.channel.close();
      } catch (IOException ignored) {
      }
   }
}
