package dev.aell.voxymapaddon.client.nav;

/** Сетка для поиска пути: тип и высота поверхности в каждой клетке {@code cell}×{@code cell} блоков. */
public record NavGrid(int originX, int originZ, int cell, int width, int depth, byte[] kinds, short[] heights) {
   public static NavGrid empty(int originX, int originZ, int cell, int width, int depth) {
      return new NavGrid(originX, originZ, cell, width, depth, new byte[width * depth], new short[width * depth]);
   }

   private static byte[] spareKinds = new byte[0];
   private static short[] spareHeights = new short[0];

   /**
    * Like {@link #empty}, but on arrays kept from the last plan (route worker thread only): plans run every few seconds
    * while moving, and fresh multi-megabyte arrays each time made the garbage collector pause the game.
    */
   static NavGrid reused(int originX, int originZ, int cell, int width, int depth) {
      int cells = width * depth;
      if (spareKinds.length < cells) {
         spareKinds = new byte[cells];
         spareHeights = new short[cells];
      } else {
         java.util.Arrays.fill(spareKinds, 0, cells, (byte)0);
         java.util.Arrays.fill(spareHeights, 0, cells, (short)0);
      }
      return new NavGrid(originX, originZ, cell, width, depth, spareKinds, spareHeights);
   }

   public int cells() {
      return this.width * this.depth;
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
