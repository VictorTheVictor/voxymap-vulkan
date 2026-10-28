package dev.aell.voxymapaddon.client.map;

public final class NetherRoofPolicy {
   static final float ROOF_MARGIN = 32.0F;
   static final float MIN_APERTURE_Y_FROM_FLOOR = 48.0F;
   static final float CLOSE_ZOOM_BLOCKS_PER_PIXEL = 0.55F;
   static final float WIDE_ZOOM_BLOCKS_PER_PIXEL = 1.0F;
   static final float CLOSE_ZOOM_HEADROOM = 16.0F;
   static final float WIDE_ZOOM_HEADROOM = 46.0F;

   private NetherRoofPolicy() {
   }

   public static float cutoff(int minY, int logicalHeight) {
      return Math.max((float)minY, minY + logicalHeight - 32.0F);
   }

   public static NetherRoofPolicy.Aperture aperture(int minY, int logicalHeight, double viewY, double blocksPerPixel, int viewportMinPixels) {
      float roofCutoff = cutoff(minY, logicalHeight);
      double safeViewY = Double.isFinite(viewY) ? viewY : minY + 48.0F;
      double safeBlocksPerPixel = Double.isFinite(blocksPerPixel) && blocksPerPixel > 0.0 ? blocksPerPixel : 1.0;
      int safeViewportMinPixels = Math.max(1, viewportMinPixels);
      double zoomBlend = clamp((safeBlocksPerPixel - 0.55F) / 0.45F, 0.0, 1.0);
      double headroom = 16.0 + 30.0 * smoothStep(zoomBlend);
      float apertureFloor = Math.min(roofCutoff, minY + 48.0F);
      float innerCutoff = (float)clamp(safeViewY + headroom, apertureFloor, roofCutoff);
      float radius = (float)clamp(safeViewportMinPixels * safeBlocksPerPixel * 0.62, 96.0, 768.0);
      return new NetherRoofPolicy.Aperture(innerCutoff, radius);
   }

   private static double smoothStep(double value) {
      return value * value * (3.0 - 2.0 * value);
   }

   private static double clamp(double value, double min, double max) {
      return Math.max(min, Math.min(max, value));
   }

   public record Aperture(float innerCutoff, float radius) {
   }
}
