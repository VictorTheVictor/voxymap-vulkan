package dev.aell.voxymapaddon.client.map;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Откуда берутся блоки: чанк клиента или секции мира Voxy. Локальные координаты могут быть -1 (соседний столбец
 * для теней склонов); высоты — в единицах строки блоков источника (у Voxy на дальних уровнях строка = 2^уровень блоков).
 */
public interface ColumnSource {
   boolean has(int lx, int lz);

   BlockState state(int lx, int y, int lz);

   /** Первая свободная высота над верхним блоком столбца (как карта высот) или Integer.MIN_VALUE. */
   int surface(int lx, int lz);

   int sectionHeight();

   int blockLight(int lx, int y, int lz);

   int skyLight(int lx, int y, int lz);

   int minY();

   int maxY();

   int baseX();

   int baseZ();

   net.minecraft.client.renderer.block.BlockAndTintGetter tint(int lx, int lz);

   /** Мировые координаты колонки (у источника с шагом колонки идут не подряд). */
   default int worldX(int lx) {
      return this.baseX() + lx;
   }

   default int worldZ(int lz) {
      return this.baseZ() + lz;
   }
}
