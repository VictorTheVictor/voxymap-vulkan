package dev.aell.voxymapaddon.client.map;

public record MapShareBounds(int minSectionX, int maxSectionX, int minSectionZ, int maxSectionZ) {
   private static final int SECTION_SIZE = 32;

   public MapShareBounds(int minSectionX, int maxSectionX, int minSectionZ, int maxSectionZ) {
      if (minSectionX <= maxSectionX && minSectionZ <= maxSectionZ) {
         this.minSectionX = minSectionX;
         this.maxSectionX = maxSectionX;
         this.minSectionZ = minSectionZ;
         this.maxSectionZ = maxSectionZ;
      } else {
         throw new IllegalArgumentException("Map share bounds must be normalized");
      }
   }

   public static MapShareBounds fromBlockCoordinates(double x1, double z1, double x2, double z2) {
      int sx1 = Math.floorDiv((int)Math.floor(x1), 32);
      int sz1 = Math.floorDiv((int)Math.floor(z1), 32);
      int sx2 = Math.floorDiv((int)Math.floor(x2), 32);
      int sz2 = Math.floorDiv((int)Math.floor(z2), 32);
      return new MapShareBounds(Math.min(sx1, sx2), Math.max(sx1, sx2), Math.min(sz1, sz2), Math.max(sz1, sz2));
   }

   public boolean containsSection(int sectionX, int sectionZ) {
      return sectionX >= this.minSectionX && sectionX <= this.maxSectionX && sectionZ >= this.minSectionZ && sectionZ <= this.maxSectionZ;
   }

   public int minBlockX() {
      return this.minSectionX * 32;
   }

   public int maxBlockXExclusive() {
      return (this.maxSectionX + 1) * 32;
   }

   public int minBlockZ() {
      return this.minSectionZ * 32;
   }

   public int maxBlockZExclusive() {
      return (this.maxSectionZ + 1) * 32;
   }

   public int widthBlocks() {
      return this.maxBlockXExclusive() - this.minBlockX();
   }

   public int depthBlocks() {
      return this.maxBlockZExclusive() - this.minBlockZ();
   }
}
