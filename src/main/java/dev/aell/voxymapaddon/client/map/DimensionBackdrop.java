package dev.aell.voxymapaddon.client.map;

import net.minecraft.world.level.dimension.DimensionType;

/**
 * Фон 3D-карты, когда показано другое измерение ({@link MapViewState#foreign3D}): небо и туман — как в показанном
 * измерении, а не как там, где стоит игрок. Незер — без неба, туман пустошей Незера (#330808); Энд — небо Энда, туман
 * Энда (#181318). Другой обычный мир — как есть. Цвета — из данных игры 26.3 (биом nether_wastes, тип измерения the_end).
 */
public final class DimensionBackdrop {
   private DimensionBackdrop() {
   }

   /** Путь показанного чужого измерения в 3D (the_nether, the_end…) или null — своё. */
   private static String foreignPath() {
      if (!MapViewState.foreign3D || MapViewState.viewedKey == null || !VoxyMapCameraController.isActive()) {
         return null;
      }

      return MapViewState.viewedKey.dimension().getPath();
   }

   /** Небо показанного измерения или null — не менять. */
   public static DimensionType.Skybox skybox() {
      String path = foreignPath();
      if ("the_nether".equals(path)) {
         return DimensionType.Skybox.NONE;
      }

      return "the_end".equals(path) ? DimensionType.Skybox.END : null;
   }

   private static String lastLit;
   private static String lastSeen;

   /** Измерение света сменилось с прошлого кадра (своё ↔ Незер / Энд). */
   public static boolean lightChanged() {
      String path = foreignPath();
      String lit = "the_nether".equals(path) || "the_end".equals(path) ? path : null;
      boolean changed = !java.util.Objects.equals(lit, lastSeen);
      lastSeen = lit;
      return changed;
   }

   /**
    * Свет показанного измерения в карте освещения (данные 26.3: Незер — общий свет #302821, небесный #7a7aff; Энд — общий
    * #3f473f, небесный #ac60cd, множитель неба 0). Своё — без изменений; после возврата карта освещения пересчитывается.
    */
   public static void applyLight(net.minecraft.client.renderer.state.LightmapRenderState state) {
      String path = foreignPath();
      boolean nether = "the_nether".equals(path);
      boolean end = "the_end".equals(path);
      String lit = nether || end ? path : null;
      if (!java.util.Objects.equals(lit, lastLit)) {
         // сменилось измерение света — пересчитать карту освещения сейчас, а не при следующем мерцании факелов
         state.needsUpdate = true;
         lastLit = lit;
      }

      if (lit == null) {
         return;
      }

      state.needsUpdate = true;
      state.skyFactor = 0.0F;
      state.skyLightColor = rgb(nether ? 0x7A7AFF : 0xAC60CD);
      state.ambientColor = rgb(nether ? 0x302821 : 0x3F473F);
   }

   private static org.joml.Vector3f rgb(int c) {
      return new org.joml.Vector3f((c >> 16 & 0xFF) / 255.0F, (c >> 8 & 0xFF) / 255.0F, (c & 0xFF) / 255.0F);
   }

   /** Цвет тумана (и фона без неба) показанного измерения, 0xRRGGBB, или -1 — не менять. */
   public static int fogColor() {
      String path = foreignPath();
      if ("the_nether".equals(path)) {
         return 0x330808;
      }

      return "the_end".equals(path) ? 0x181318 : -1;
   }
}
