package dev.aell.voxymapaddon.client.map;

import java.util.UUID;
import net.minecraft.client.Minecraft;

/**
 * Фокус на игроке в 3D-карте: блоки, которые закрывают игрока от камеры, убираются вокруг него («колодец» до пола под
 * ним), а к краю круга мир плавно перетекает обратно через размытие со слабой линзой. Круг — на экране, радиус
 * {@link VoxyMapSettings#focusSize()} точек интерфейса при любом приближении. Сам отсев — в шейдере Voxy
 * ({@link VoxyShaderPatcher}), край — {@link FocusCompositor}.
 *
 * <p>Цель — любой игрок: свой (по умолчанию) или выбранный в меню. Где цель, сообщает карта каждый кадр
 * ({@link #publish}): нашлась в показанном измерении — фокус работает и камера держится на ней; нет (другое измерение,
 * не видна) — фокус на паузе и возобновится, как только цель снова будет в показанном измерении.
 */
public final class PlayerFocus {
   /** Уровень невидимого света над целью (как факел в руке у LambDynamicLights, только слабее). */
   public static final float LAMP_LEVEL = 9.0F;

   /** Цель: null — свой игрок. */
   private static UUID target;
   private static String targetName;
   private static boolean found;
   private static double x;
   private static double y;
   private static double z;
   private static double feet;

   private PlayerFocus() {
   }

   /** Включён ли фокус (плитка «Фокус»), независимо от того, видна ли цель сейчас. */
   public static boolean enabled() {
      return VoxyMapSettings.playerFocus();
   }

   public static void setEnabled(boolean on) {
      VoxyMapSettings.setPlayerFocus(on);
   }

   /** Фокус на игроке uuid (null — на себе): включает фокус и меняет цель. */
   public static void focusOn(UUID uuid, String name) {
      Minecraft mc = Minecraft.getInstance();
      boolean self = uuid == null || mc.player != null && uuid.equals(mc.player.getUUID());
      target = self ? null : uuid;
      targetName = self ? null : name;
      found = false;
      setEnabled(true);
   }

   /** Цель фокуса: null — свой игрок. */
   public static UUID target() {
      return target;
   }

   /** Имя цели (для подписи), null — свой игрок. */
   public static String targetName() {
      return targetName;
   }

   /** Цель — этот игрок (uuid null — свой). */
   public static boolean isTarget(UUID uuid) {
      Minecraft mc = Minecraft.getInstance();
      if (target == null) {
         return uuid == null || mc.player != null && uuid.equals(mc.player.getUUID());
      }

      return target.equals(uuid);
   }

   /**
    * Карта сообщает, где цель в показанном измерении (точка — середина роста игрока); found=false — цели там нет.
    * Вызывается каждый кадр, пока открыта карта.
    */
   public static void publish(boolean present, double px, double py, double pz) {
      publish(present, px, py, pz, py - 0.9);
   }

   /** То же, с высотой ног цели (по ней идёт срез: всё выше пола под целью убирается). */
   public static void publish(boolean present, double px, double py, double pz, double feetY) {
      String test = System.getProperty("voxymap.focusAt");
      if (test != null) {
         // самотест: цель в заданной точке (например, глубоко под землёй — вырез виден наверняка)
         String[] p = test.split(",");
         present = true;
         px = Double.parseDouble(p[0]);
         py = Double.parseDouble(p[1]);
         pz = Double.parseDouble(p[2]);
         feetY = py - 0.9;
      }

      found = present;
      if (present) {
         x = px;
         y = py;
         z = pz;
         feet = feetY;
      }
   }

   /** Фокус сейчас действует: включён, 3D-камера карты, цель видна в показанном измерении. */
   public static boolean active() {
      return enabled() && found && VoxyMapCameraController.isActive() && !WindowMapState.rendering();
   }

   /** Фокус включён, но цель не в показанном измерении (пауза). */
   public static boolean suspended() {
      return enabled() && !found;
   }

   public static double x() {
      return x;
   }

   public static double y() {
      return y;
   }

   public static double z() {
      return z;
   }

   /** Высота ног цели. */
   public static double feet() {
      return feet;
   }

   /**
    * Высота среза: убирается только то, что выше. На блок выше пола — ступени, плиты, бортики и всё по пояс остаются
    * (неровный пол Незера в фокусе пропадал дырами); убираются стены и крыши, которые закрывают голову и тело.
    */
   public static float cutY() {
      return (float)(feet + 1.01);
   }

   /** Радиус области на экране, точек интерфейса. */
   public static double sizeGuiPixels() {
      return VoxyMapSettings.focusSize();
   }

   /** Карта закрылась: до следующего кадра карты цель неизвестна. */
   public static void mapClosed() {
      found = false;
   }
}
