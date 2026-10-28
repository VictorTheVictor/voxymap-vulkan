package dev.aell.voxymapaddon.client.map;

/**
 * Срез слоёв в 3D-карте (как слои Litematica: всё выше среза убрано). Высота уходит в шейдер Voxy попиксельно,
 * обычные чанки рядом с игроком на это время прячутся (их шейдер не срезать) — вместо них виден Voxy.
 */
public final class MapLayers {
   private static volatile boolean active3d;
   /** Только для самотеста: крышка и срез без открытой 3D-карты (в обычном виде). */
   private static volatile boolean forced;
   private static volatile int sliceY;
   private static volatile double viewX;
   private static volatile double viewZ;
   private static volatile double viewBpp = 1.0;
   private static volatile double[] viewBounds = {-256.0, -256.0, 256.0, 256.0};

   private MapLayers() {
   }

   public static void set3D(boolean on, int y) {
      active3d = on;
      sliceY = y;
   }

   /** Где смотрит 3D-карта: по этому выбирается, какие плитки крышки среза рисовать и насколько подробные. */
   public static void setView(double x, double z, double bpp, double[] bounds) {
      viewX = x;
      viewZ = z;
      viewBpp = bpp;
      viewBounds = bounds;
   }

   /** Крышка среза в мире (вызывается из сбора геометрии кадра). */
   public static void renderCap(net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext context) {
      if (!active()) {
         return;
      }

      try {
         // крышка — с карты показанного измерения (иначе в 3D Энда лежал срез обычного мира)
         Map2dEngine engine = MapViewState.foreign3D && MapViewState.viewedKey != null ? Map2dEngine.view(MapViewState.viewedKey) : Map2dEngine.get();
         if (engine != null) {
            engine.tiles().drawCap3D(context, sliceY, viewX, viewZ, viewBpp, viewBounds);
         }
      } catch (RuntimeException | LinkageError e) {
         dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.warn("[VoxyMap] layer cap render failed", e);
         active3d = false;
      }
   }

   /** Срез включён и карта сейчас рисует 3D-вид. */
   public static boolean active() {
      return active3d && (VoxyMapCameraController.isActive() || forced);
   }

   static void force(boolean on) {
      forced = on;
   }

   /** Самотест: включить срез на высоте y в обычном виде, вид вокруг (x, z). */
   public static void debugForce(boolean on, int y, double x, double z) {
      force(on);
      set3D(on, y);
      setView(x, z, 0.25, new double[]{x - 200.0, z - 200.0, x + 200.0, z + 200.0});
   }

   /** Высота плоскости среза (верх блоков слоя) для шейдера; без среза — очень далеко вверху. */
   public static float cutY() {
      // верхние грани слоя среза отбрасываются тоже: их место занимает крышка (иначе две плоскости на одной высоте мерцали бы)
      return active() ? sliceY + 0.999F : 1.0E8F;
   }
}
