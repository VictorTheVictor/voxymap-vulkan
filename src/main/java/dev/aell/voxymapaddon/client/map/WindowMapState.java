package dev.aell.voxymapaddon.client.map;

/**
 * Рисуется ли сейчас 3D-окно карты. Отдельно от {@link WindowMapRenderer}: тот работает с классами Voxy, а этот флаг
 * читают и места, которым Voxy не нужен (без Voxy флаг просто всегда false).
 */
public final class WindowMapState {
   static volatile boolean rendering;

   private WindowMapState() {
   }

   public static boolean rendering() {
      return rendering;
   }
}
