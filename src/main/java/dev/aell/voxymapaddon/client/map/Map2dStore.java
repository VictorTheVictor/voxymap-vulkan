package dev.aell.voxymapaddon.client.map;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Дисковый кэш 2D-карты (voxymap/map2d/&lt;сервер&gt;/&lt;сид&gt;/&lt;измерение&gt;/), чтобы при каждом открытии карты не разбирать
 * заново гигабайты NBT кэша Bobby.
 * <ul>
 * <li>r.X.Z.vm2 — регион 512×512 блоков: уровни 2 (128²), 1 (256²), 0 (512²) и высоты верха колонок; уровень 2
 * лежит первым и читается отдельно, когда карта сильно отдалена;</li>
 * <li>o.L.X.Z.vm2 — плитка обзора уровня L ≥ 3 (128², одна точка = 2^L блоков), собранная из уровней ниже.</li>
 * </ul>
 * Пиксели хранятся плоскостями A, R, G, B с разностью соседних по строке — так рельеф жмётся в несколько раз лучше.
 * Файл недействителен при другой подписи (формат, ресурспаки) — тогда регион считается заново.
 */
final class Map2dStore {
   private static final int MAGIC_REGION = 0x564D3252;
   private static final int MAGIC_OVERVIEW = 0x564D324F;
   static final int REGION = 512;

   private final Path dir;
   private final int signature;

   Map2dStore(Path dir, int signature) {
      this.dir = dir;
      this.signature = signature;
   }

   Path dir() {
      return this.dir;
   }

   private Path regionPath(int rx, int rz) {
      return this.dir.resolve("r." + rx + "." + rz + ".vm2");
   }

   private Path overviewPath(int lvl, int tx, int tz) {
      return this.dir.resolve("o." + lvl + "." + tx + "." + tz + ".vm2");
   }

   /** Время файла Bobby, по которому регион был посчитан; -1 — кэша нет или он чужой. */
   long regionStamp(int rx, int rz) {
      return this.regionStamp(rx, rz, false);
   }

   /** full — файл годен, только если в нём есть подробные уровни (у поверхности они обязаны быть). */
   long regionStamp(int rx, int rz, boolean full) {
      Path file = this.regionPath(rx, rz);
      if (!Files.isRegularFile(file)) {
         return -1L;
      }

      try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file), 64))) {
         if (in.readInt() != MAGIC_REGION || in.readInt() != this.signature) {
            return -1L;
         }

         long stamp = in.readLong();
         if (full) {
            in.skipNBytes(in.readInt());
            int l1 = in.readInt();
            in.skipNBytes(l1);
            int l0 = in.readInt();
            if (l1 == 0 || l0 == 0) {
               return -1L;
            }
         }

         return stamp;
      } catch (IOException e) {
         return -1L;
      }
   }

   /** Пиксели уровня lvl (0..2) региона, ARGB, сторона 512 >> lvl; null — нет кэша. */
   int[] readRegionLevel(int rx, int rz, int lvl) {
      Path file = this.regionPath(rx, rz);
      if (!Files.isRegularFile(file)) {
         return null;
      }

      try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file), 65536))) {
         if (in.readInt() != MAGIC_REGION || in.readInt() != this.signature) {
            return null;
         }

         in.readLong();
         for (int l = 2; l > lvl; l--) {
            in.skipNBytes(in.readInt());
         }

         int side = REGION >> lvl;
         int len = in.readInt();
         return len == 0 ? null : decodePixels(in.readNBytes(len), side * side);
      } catch (IOException | DataFormatException | RuntimeException e) {
         return null;
      }
   }

   /** Высоты верха колонок региона (512²); null — нет кэша. */
   short[] readTops(int rx, int rz) {
      Path file = this.regionPath(rx, rz);
      if (!Files.isRegularFile(file)) {
         return null;
      }

      try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file), 65536))) {
         if (in.readInt() != MAGIC_REGION || in.readInt() != this.signature) {
            return null;
         }

         in.readLong();
         for (int l = 2; l >= 0; l--) {
            in.skipNBytes(in.readInt());
         }

         int len = in.readInt();
         return len == 0 ? null : decodeShorts(in.readNBytes(len), REGION * REGION);
      } catch (IOException | DataFormatException | RuntimeException e) {
         return null;
      }
   }

   void writeRegion(int rx, int rz, long stamp, int[] l0, int[] l1, int[] l2, short[] tops) throws IOException {
      Files.createDirectories(this.dir);
      // у срезов слоёв на отдалении подробных уровней может не быть — пустой блок
      byte[] b2 = encodePixels(l2, REGION >> 2);
      byte[] b1 = l1 == null ? new byte[0] : encodePixels(l1, REGION >> 1);
      byte[] b0 = l0 == null ? new byte[0] : encodePixels(l0, REGION);
      byte[] bt = tops == null ? new byte[0] : encodeShorts(tops, REGION);
      Path tmp = this.dir.resolve("r." + rx + "." + rz + "." + Thread.currentThread().threadId() + ".tmp");
      try (DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(Files.newOutputStream(tmp), 65536))) {
         o.writeInt(MAGIC_REGION);
         o.writeInt(this.signature);
         o.writeLong(stamp);
         for (byte[] b : new byte[][]{b2, b1, b0, bt}) {
            o.writeInt(b.length);
            o.write(b);
         }
      }

      Files.move(tmp, this.regionPath(rx, rz), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
   }

   int[] readOverview(int lvl, int tx, int tz) {
      Path file = this.overviewPath(lvl, tx, tz);
      if (!Files.isRegularFile(file)) {
         return null;
      }

      try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(Files.newInputStream(file), 32768))) {
         if (in.readInt() != MAGIC_OVERVIEW || in.readInt() != this.signature) {
            return null;
         }

         return decodePixels(in.readNBytes(in.readInt()), Map2dEngine.W * Map2dEngine.W);
      } catch (IOException | DataFormatException | RuntimeException e) {
         return null;
      }
   }

   void writeOverview(int lvl, int tx, int tz, int[] pixels) throws IOException {
      Files.createDirectories(this.dir);
      byte[] b = encodePixels(pixels, Map2dEngine.W);
      Path tmp = this.dir.resolve("o." + lvl + "." + tx + "." + tz + "." + Thread.currentThread().threadId() + ".tmp");
      try (DataOutputStream o = new DataOutputStream(Files.newOutputStream(tmp))) {
         o.writeInt(MAGIC_OVERVIEW);
         o.writeInt(this.signature);
         o.writeInt(b.length);
         o.write(b);
      }

      Files.move(tmp, this.overviewPath(lvl, tx, tz), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
   }

   /** Ограничение папки (кэш срезов слоёв): если больше limit байт — удаляются самые давние файлы до 80% лимита. */
   static void trim(Path root, long limit) {
      if (!Files.isDirectory(root)) {
         return;
      }

      try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
         java.util.List<Path> files = walk.filter(Files::isRegularFile).collect(java.util.stream.Collectors.toList());
         long total = 0L;
         java.util.Map<Path, long[]> info = new java.util.HashMap<>();
         for (Path f : files) {
            long size = Files.size(f);
            total += size;
            info.put(f, new long[]{size, Files.getLastModifiedTime(f).toMillis()});
         }

         if (total <= limit) {
            return;
         }

         files.sort((a, b) -> Long.compare(info.get(a)[1], info.get(b)[1]));
         for (Path f : files) {
            if (total <= limit * 8 / 10) {
               break;
            }

            total -= info.get(f)[0];
            Files.deleteIfExists(f);
         }
      } catch (IOException ignored) {
      }
   }

   void deleteOverview(int lvl, int tx, int tz) {
      try {
         Files.deleteIfExists(this.overviewPath(lvl, tx, tz));
      } catch (IOException ignored) {
      }
   }

   // ------------------------------------------------------------------------------------- кодирование

   /**
    * Scratch for the encoders, kept per thread: a 512² region needs 1 MB of raw bytes, and a fresh array that big each
    * save is a "humongous" object for the G1 collector, whose clean-ups showed up as hitches every 10-20 s.
    */
   private static final ThreadLocal<byte[][]> RAW = ThreadLocal.withInitial(() -> new byte[1][0]);

   private static byte[] scratch(int size) {
      byte[][] holder = RAW.get();
      if (holder[0].length < size) {
         holder[0] = new byte[size];
      }
      return holder[0];
   }

   private static byte[] encodePixels(int[] px, int side) {
      byte[] raw = scratch(px.length * 4);
      int n = px.length;
      for (int plane = 0; plane < 4; plane++) {
         int shift = 24 - plane * 8;
         int base = plane * n;
         for (int row = 0; row < n; row += side) {
            int prev = 0;
            for (int i = row; i < row + side; i++) {
               int v = px[i] >>> shift & 0xFF;
               raw[base + i] = (byte)(v - prev);
               prev = v;
            }
         }
      }

      return deflate(raw, px.length * 4);
   }

   private static int[] decodePixels(byte[] packed, int n) throws DataFormatException {
      byte[] raw = inflate(packed, n * 4);
      int side = (int)Math.round(Math.sqrt(n));
      int[] px = new int[n];
      for (int plane = 0; plane < 4; plane++) {
         int shift = 24 - plane * 8;
         int base = plane * n;
         for (int row = 0; row < n; row += side) {
            int prev = 0;
            for (int i = row; i < row + side; i++) {
               prev = prev + raw[base + i] & 0xFF;
               px[i] |= prev << shift;
            }
         }
      }

      return px;
   }

   private static byte[] encodeShorts(short[] v, int side) {
      byte[] raw = scratch(v.length * 2);
      int n = v.length;
      for (int row = 0; row < n; row += side) {
         int prev = 0;
         for (int i = row; i < row + side; i++) {
            int d = v[i] - prev;
            prev = v[i];
            raw[i] = (byte)(d >> 8);
            raw[n + i] = (byte)d;
         }
      }

      return deflate(raw, v.length * 2);
   }

   private static short[] decodeShorts(byte[] packed, int n) throws DataFormatException {
      byte[] raw = inflate(packed, n * 2);
      int side = (int)Math.round(Math.sqrt(n));
      short[] v = new short[n];
      for (int row = 0; row < n; row += side) {
         int prev = 0;
         for (int i = row; i < row + side; i++) {
            short d = (short)((raw[i] & 0xFF) << 8 | raw[n + i] & 0xFF);
            prev = (short)(prev + d);
            v[i] = (short)prev;
         }
      }

      return v;
   }

   private static byte[] deflate(byte[] raw, int length) {
      Deflater deflater = new Deflater(4);
      try {
         deflater.setInput(raw, 0, length);
         deflater.finish();
         ByteArrayOutputStream out = new ByteArrayOutputStream(length / 8 + 64);
         byte[] buf = new byte[65536];
         while (!deflater.finished()) {
            int len = deflater.deflate(buf);
            out.write(buf, 0, len);
         }

         return out.toByteArray();
      } finally {
         deflater.end();
      }
   }

   private static byte[] inflate(byte[] packed, int size) throws DataFormatException {
      Inflater inflater = new Inflater();
      try {
         inflater.setInput(packed);
         byte[] raw = new byte[size];
         int off = 0;
         while (off < size && !inflater.finished()) {
            int n = inflater.inflate(raw, off, size - off);
            if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
               break;
            }

            off += n;
         }

         if (off != size) {
            throw new DataFormatException("short");
         }

         return raw;
      } finally {
         inflater.end();
      }
   }
}
