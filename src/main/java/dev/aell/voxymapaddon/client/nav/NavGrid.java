package dev.aell.voxymapaddon.client.nav;

/** Сетка для поиска пути: тип и высота поверхности в каждой клетке {@code cell}×{@code cell} блоков. */
public record NavGrid(int originX, int originZ, int cell, int width, int depth, byte[] kinds, short[] heights) {
   public static NavGrid empty(int originX, int originZ, int cell, int width, int depth) {
      return new NavGrid(originX, originZ, cell, width, depth, new byte[width * depth], new short[width * depth]);
   }

   public int index(int cellX, int cellZ) {
      return cellZ * this.width + cellX;
   }

   public boolean contains(int cellX, int cellZ) {
      return cellX >= 0 && cellZ >= 0 && cellX < this.width && cellZ < this.depth;
   }

   public int cellX(double blockX) {
      return (int)Math.floor((blockX - this.originX) / this.cell);
   }

   public int cellZ(double blockZ) {
      return (int)Math.floor((blockZ - this.originZ) / this.cell);
   }

   public double centerX(int cellX) {
      return this.originX + (double)cellX * this.cell + this.cell / 2.0;
   }

   public double centerZ(int cellZ) {
      return this.originZ + (double)cellZ * this.cell + this.cell / 2.0;
   }

   public byte kind(int index) {
      return this.kinds[index];
   }

   public int height(int index) {
      return this.heights[index];
   }

   public void set(int cellX, int cellZ, byte kind, int height) {
      int index = this.index(cellX, cellZ);
      this.kinds[index] = kind;
      this.heights[index] = (short)height;
   }
}
