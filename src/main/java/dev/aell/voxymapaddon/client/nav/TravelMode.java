package dev.aell.voxymapaddon.client.nav;

/** Способ передвижения на отрезке маршрута и его средняя скорость (секунд на блок, для оценки времени). */
public enum TravelMode {
   WALK(0.2, "walk"),
   SWIM(0.5, "swim"),
   BOAT(0.125, "boat"),
   ELYTRA(1.0 / 30.0, "elytra");

   private final double secondsPerBlock;
   private final String key;

   TravelMode(double secondsPerBlock, String key) {
      this.secondsPerBlock = secondsPerBlock;
      this.key = key;
   }

   public double secondsPerBlock() {
      return this.secondsPerBlock;
   }

   /** Суффикс ключей перевода: hud.voxymapaddon.route.mode.&lt;key&gt;. */
   public String key() {
      return this.key;
   }
}
