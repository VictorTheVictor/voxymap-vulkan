package dev.aell.voxymapaddon.client.map;

public final class MinimapPlacement {
   public static final int MARGIN = 8;
   /** На каком расстоянии (px GUI) мини-карта прилипает к краю или центру. */
   public static final int SNAP_DISTANCE = 6;
   static final double MIN_NIGHT_BRIGHTNESS = 0.55;
   static final int MAX_SKY_DARKEN = 11;

   private MinimapPlacement() {
   }

   public static MinimapPlacement.Placement place(
      int guiWidth, int guiHeight, int size, int infoHeight, VoxyMapSettings.MinimapCorner corner, double fractionX, double fractionY, int topOffset
   ) {
      int x;
      int y;
      switch (corner) {
         case TOP_RIGHT:
            x = guiWidth - 8 - size;
            y = 8 + topOffset;
            break;
         case BOTTOM_RIGHT:
            x = guiWidth - 8 - size;
            y = guiHeight - 8 - size - infoHeight;
            break;
         case CUSTOM:
            x = 8 + (int)Math.round(clamp01(fractionX) * freeSpace(guiWidth, size));
            y = 8 + (int)Math.round(clamp01(fractionY) * freeSpace(guiHeight, size));
            break;
         default:
            x = 8;
            y = 8;
      }

      boolean infoAbove = infoHeight > 0 && y + size + infoHeight > guiHeight - 2 && y - infoHeight >= 0;
      boolean anchorRight = x + size / 2 > guiWidth / 2;
      return new MinimapPlacement.Placement(x, y, infoAbove, anchorRight);
   }

   public static int freeSpace(int guiExtent, int size) {
      return Math.max(0, guiExtent - 16 - size);
   }

   public static double fraction(int position, int guiExtent, int size) {
      int free = freeSpace(guiExtent, size);
      return free == 0 ? 0.0 : clamp01((double)(position - 8) / free);
   }

   /** Прилипание по одной оси: к левому/верхнему краю, правому/нижнему или центру; guide — где рисовать направляющую. */
   public static Snap snap(int position, int guiExtent, int size) {
      int start = MARGIN;
      int end = guiExtent - MARGIN - size;
      int center = (guiExtent - size) / 2;
      int best = position;
      int guide = Snap.NONE;
      int bestDistance = SNAP_DISTANCE + 1;
      // {куда прилипнуть, где линия-направляющая}
      int[][] targets = new int[][]{{start, start}, {end, end + size}, {center, guiExtent / 2}};
      for (int[] target : targets) {
         int distance = Math.abs(position - target[0]);
         if (distance <= SNAP_DISTANCE && distance < bestDistance) {
            best = target[0];
            guide = target[1];
            bestDistance = distance;
         }
      }

      return new Snap(best, guide);
   }

   public static double nightBrightness(int skyDarken) {
      double darkness = Math.max(0, Math.min(11, skyDarken)) / 11.0;
      return 1.0 - darkness * 0.44999999999999996;
   }

   private static double clamp01(double value) {
      return Math.max(0.0, Math.min(1.0, value));
   }

   public record Placement(int x, int y, boolean infoAbove, boolean anchorRight) {
   }

   /** Итог прилипания: новая позиция и линия-направляющая (NONE — не прилипло). */
   public record Snap(int position, int guide) {
      public static final int NONE = Integer.MIN_VALUE;

      public boolean snapped() {
         return this.guide != NONE;
      }
   }
}
