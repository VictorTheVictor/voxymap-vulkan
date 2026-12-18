package dev.aell.voxymapaddon.client.compat;

/**
 * Mth.clamp из 26.3 (в 26.4 его убрали). В отличие от Math.clamp не бросает исключение, если min > max:
 * экраны прокрутки полагаются на это, когда содержимое короче окна.
 */
public final class Clamp {
   private Clamp() {
   }

   public static int clamp(int value, int min, int max) {
      return value < min ? min : Math.min(value, max);
   }

   public static float clamp(float value, float min, float max) {
      return value < min ? min : Math.min(value, max);
   }

   public static double clamp(double value, double min, double max) {
      return value < min ? min : Math.min(value, max);
   }
}
