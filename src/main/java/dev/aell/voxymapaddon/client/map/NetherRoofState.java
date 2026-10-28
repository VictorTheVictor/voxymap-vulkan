package dev.aell.voxymapaddon.client.map;

public final class NetherRoofState {
   public static final float NO_CUT_VALUE = 1.0E8F;
   private static float uniformCutoff = 1.0E8F;
   private static float apertureCenterX;
   private static float apertureCenterZ;
   private static float apertureInnerCutoff = 1.0E8F;
   private static float apertureRadius;

   private NetherRoofState() {
   }

   public static void setUniformCutoff(float cutoff) {
      uniformCutoff = cutoff;
   }

   public static void setAperture(double centerX, double centerZ, float innerCutoff, float radius) {
      apertureCenterX = (float)centerX;
      apertureCenterZ = (float)centerZ;
      apertureInnerCutoff = innerCutoff;
      apertureRadius = radius;
   }

   public static void clearAperture() {
      apertureInnerCutoff = 1.0E8F;
      apertureRadius = 0.0F;
   }

   public static float uniformCutoff() {
      return uniformCutoff;
   }

   public static float apertureCenterX() {
      return apertureCenterX;
   }

   public static float apertureCenterZ() {
      return apertureCenterZ;
   }

   public static float apertureInnerCutoff() {
      return apertureInnerCutoff;
   }

   public static float apertureRadius() {
      return apertureRadius;
   }
}
