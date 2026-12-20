package dev.aell.voxymapaddon.client.nav;

/** Прямоугольник местности под поиск пути и уровень детализации Voxy (клетка = 2^level блоков). */
public record NavArea(int level, int originX, int originZ, int width, int depth) {
   static final int MAX_CELLS = 1_600_000;
   static final int MAX_LEVEL = 4;
   static final double MIN_MARGIN = 96.0;
   static final double MARGIN_SHARE = 0.3;
   static final double FINE_DISTANCE = 400.0;
   static final double MEDIUM_DISTANCE = 1500.0;

   public int cell() {
      return 1 << this.level;
   }

   public long cells() {
      return (long)this.width * this.depth;
   }

   /** Область вокруг старта и цели с запасом по краям; null, если даже самый грубый уровень не влезает. */
   public static NavArea around(double startX, double startZ, double goalX, double goalZ) {
      double distance = Math.hypot(goalX - startX, goalZ - startZ);
      double margin = Math.max(MIN_MARGIN, distance * MARGIN_SHARE);
      double minX = Math.min(startX, goalX) - margin;
      double maxX = Math.max(startX, goalX) + margin;
      double minZ = Math.min(startZ, goalZ) - margin;
      double maxZ = Math.max(startZ, goalZ) + margin;
      int level = distance < FINE_DISTANCE ? 0 : (distance < MEDIUM_DISTANCE ? 1 : 2);
      for (; level <= MAX_LEVEL; level++) {
         NavArea area = of(level, minX, minZ, maxX, maxZ);
         if (area.cells() <= MAX_CELLS) {
            return area;
         }
      }
      return null;
   }

   /** Cells allowed for the wider, finer second look at a dry route. */
   static final int WIDE_MAX_CELLS = 4_000_000;

   /**
    * A second, wider and finer area for an on-foot route the first search missed: dry ways round a bay or a lake
    * can run well outside the first rectangle, and land bridges a block or two wide vanish at coarse cells.
    */
   public static NavArea wide(double startX, double startZ, double goalX, double goalZ) {
      double distance = Math.hypot(goalX - startX, goalZ - startZ);
      double margin = Math.max(256.0, distance * 0.8);
      double minX = Math.min(startX, goalX) - margin;
      double maxX = Math.max(startX, goalX) + margin;
      double minZ = Math.min(startZ, goalZ) - margin;
      double maxZ = Math.max(startZ, goalZ) + margin;
      int level = distance < FINE_DISTANCE * 2.5 ? 0 : (distance < MEDIUM_DISTANCE * 2.0 ? 1 : 2);
      for (; level <= MAX_LEVEL; level++) {
         NavArea area = of(level, minX, minZ, maxX, maxZ);
         if (area.cells() <= WIDE_MAX_CELLS) {
            return area;
         }
      }
      return null;
   }

   private static NavArea of(int level, double minX, double minZ, double maxX, double maxZ) {
      int cell = 1 << level;
      int originX = Math.floorDiv((int)Math.floor(minX), cell) * cell;
      int originZ = Math.floorDiv((int)Math.floor(minZ), cell) * cell;
      int width = (int)Math.ceil((maxX - originX) / cell) + 1;
      int depth = (int)Math.ceil((maxZ - originZ) / cell) + 1;
      return new NavArea(level, originX, originZ, width, depth);
   }
}
