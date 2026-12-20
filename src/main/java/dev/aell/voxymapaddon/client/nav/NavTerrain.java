package dev.aell.voxymapaddon.client.nav;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.WorldSection;
import me.cortex.voxy.common.world.other.Mapper;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.world.level.Level;

/**
 * Сканер рельефа по данным Voxy. Берёт только Voxy (наша Bobby-карта попадает в него через BobbyToVoxy).
 * Единственное место nav, где упоминаются классы Voxy: грузить только при {@code VoxyPresence.voxy()}.
 */
final class NavTerrain {
   private static final int COLUMNS = 1024;
   /** Колонка ещё ищет воздух над поверхностью (нужно только в мирах с потолком). */
   private static final byte SEEK_AIR = 0;
   private static final byte SEARCH = 1;
   private static final byte DONE = 2;
   /** В Незере и других мирах с потолком сканируем не выше игрока плюс этот запас. */
   private static final int CEILING_HEADROOM = 24;

   private final WorldEngine engine;
   private final NavArea area;
   private final int minY;
   private final int maxYExclusive;
   private final boolean ceiling;
   private final int startY;
   private final Map<Integer, Byte> codes = new HashMap<>();

   private NavTerrain(WorldEngine engine, NavArea area, int minY, int maxYExclusive, boolean ceiling, int startY) {
      this.engine = engine;
      this.area = area;
      this.minY = minY;
      this.maxYExclusive = maxYExclusive;
      this.ceiling = ceiling;
      this.startY = startY;
   }

   /** Готовит сканирование на главном потоке; null, если для мира у Voxy нет движка. */
   static NavTerrain prepare(Level level, NavArea area, int startY) {
      if (area == null) {
         return null;
      }
      WorldEngine engine = WorldIdentifier.ofEngineNullable(level);
      if (engine == null) {
         return null;
      }
      int minY = level.getMinY();
      return new NavTerrain(engine, area, minY, minY + level.getHeight(), level.dimensionType().hasCeiling(), startY);
   }

   /** Сетка по областям секций; null, если отменили или Voxy закрыл мир. Секция на ссылке движка. */
   NavGrid scan(BooleanSupplier cancelled) {
      NavGrid grid = NavGrid.reused(this.area.originX(), this.area.originZ(), this.area.cell(), this.area.width(), this.area.depth());
      int sectionBlocks = 32 << this.area.level();
      int firstX = Math.floorDiv(this.area.originX(), sectionBlocks);
      int firstZ = Math.floorDiv(this.area.originZ(), sectionBlocks);
      int lastX = Math.floorDiv(this.area.originX() + this.area.width() * this.area.cell() - 1, sectionBlocks);
      int lastZ = Math.floorDiv(this.area.originZ() + this.area.depth() * this.area.cell() - 1, sectionBlocks);
      for (int sectionZ = firstZ; sectionZ <= lastZ; sectionZ++) {
         for (int sectionX = firstX; sectionX <= lastX; sectionX++) {
            if (cancelled.getAsBoolean() || !holdRef()) {
               return null;
            }
            try {
               this.scanColumn(grid, sectionX, sectionZ, sectionBlocks);
            } finally {
               dropRef();
            }
         }
      }
      return grid;
   }

   private boolean holdRef() {
      try {
         this.engine.acquireRef();
         return true;
      } catch (IllegalStateException e) {
         return false;
      }
   }

   private void dropRef() {
      try {
         this.engine.releaseRef();
      } catch (IllegalStateException ignored) {
         // мир уже освобождён Voxy, держать нечего
      }
   }

   /** Одна колонка секций 32×32: сверху вниз ищем первый твёрдый блок у каждого из 1024 столбцов. */
   private void scanColumn(NavGrid grid, int sectionX, int sectionZ, int sectionBlocks) {
      int level = this.area.level();
      int voxel = 1 << level;
      byte[] state = new byte[COLUMNS];
      boolean[] canopy = new boolean[COLUMNS];
      int[] cellX = new int[COLUMNS];
      int[] cellZ = new int[COLUMNS];
      byte start = this.ceiling ? SEEK_AIR : SEARCH;
      int remaining = 0;
      for (int column = 0; column < COLUMNS; column++) {
         int blockX = sectionX * sectionBlocks + (column & 31) * voxel;
         int blockZ = sectionZ * sectionBlocks + (column >> 5) * voxel;
         cellX[column] = Math.floorDiv(blockX - grid.originX(), voxel);
         cellZ[column] = Math.floorDiv(blockZ - grid.originZ(), voxel);
         if (grid.contains(cellX[column], cellZ[column])) {
            state[column] = start;
            remaining++;
         } else {
            state[column] = DONE;
         }
      }
      int topY = this.ceiling ? Math.min(this.maxYExclusive, this.startY + CEILING_HEADROOM) : this.maxYExclusive;
      int topSection = Math.floorDiv(topY - 1, sectionBlocks);
      int bottomSection = Math.floorDiv(this.minY, sectionBlocks);
      Mapper mapper = this.engine.getMapper();
      for (int sectionY = topSection; sectionY >= bottomSection && remaining > 0; sectionY--) {
         WorldSection section = this.engine.acquireIfExists(level, sectionX, sectionY, sectionZ);
         if (section == null) {
            // пустой кусок = воздух: колонки, ждавшие воздуха, начинают искать поверхность
            for (int column = 0; column < COLUMNS; column++) {
               if (state[column] == SEEK_AIR) {
                  state[column] = SEARCH;
               }
            }
            continue;
         }
         try {
            long[] data = section._unsafeGetRawDataArray();
            for (int y = 31; y >= 0 && remaining > 0; y--) {
               int blockY = sectionY * sectionBlocks + y * voxel;
               if (blockY >= topY) {
                  continue;
               }
               if (blockY < this.minY) {
                  break;
               }
               for (int column = 0; column < COLUMNS; column++) {
                  byte current = state[column];
                  if (current == DONE) {
                     continue;
                  }
                  long value = data[y << 10 | column];
                  byte code = Mapper.isAir(value) ? NavBlocks.PASS : this.code(mapper, Mapper.getBlockId(value));
                  if (current == SEEK_AIR) {
                     if (code == NavBlocks.PASS || code == NavBlocks.CANOPY) {
                        state[column] = SEARCH;
                     }
                  } else if (code != NavBlocks.PASS) {
                     if (code == NavBlocks.CANOPY) {
                        canopy[column] = true;
                     } else if (code != NavBlocks.TRUNK || !canopy[column]) {
                        // ствол под кроной пропускаем: поверхность — земля под деревом
                        grid.set(cellX[column], cellZ[column], NavBlocks.surfaceKind(code, canopy[column]), blockY + voxel);
                        state[column] = DONE;
                        remaining--;
                     }
                  }
               }
            }
         } finally {
            section.release();
         }
      }
   }

   private byte code(Mapper mapper, int blockId) {
      Byte cached = this.codes.get(blockId);
      if (cached != null) {
         return cached;
      }
      byte code = NavBlocks.classify(mapper.getBlockStateFromBlockId(blockId));
      this.codes.put(blockId, code);
      return code;
   }

   /** Нашлась ли в сетке хоть одна известная клетка. */
   static boolean anyKnown(NavGrid grid) {
      byte[] kinds = grid.kinds();
      for (int i = 0, n = grid.cells(); i < n; i++) {
         if (kinds[i] != NavKind.UNKNOWN) {
            return true;
         }
      }
      return false;
   }
}
