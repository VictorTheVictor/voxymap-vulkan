package dev.aell.voxymapaddon.client.map;

import net.minecraft.client.renderer.fog.FogData;

/**
 * Если стоят и Bobby, и Voxy, Voxy — только движок 3D-вида карты: в игре мир рисует Bobby. Система отрисовки Voxy живёт всё время
 * (поэтому 3D-карта открывается мгновенно, картинка уже собрана), но вне 3D-карты:
 * <ul>
 * <li>ничего не выводит (вызовы рисования отменяются — MDICSectionRendererMixin);</li>
 * <li>обновляет свою картинку лишь раз в несколько кадров (VoxyRenderSystemMixin) — почти не нагружает игру;</li>
 * <li>не трогает игровой туман (значения до Voxy запоминаются и возвращаются после него).</li>
 * </ul>
 */
public final class VoxyRenderGate {
   /** Вне карты Voxy обновляет картинку раз в столько кадров. */
   public static final int IDLE_FRAME_STRIDE = 30;
   private static int frame;
   private static boolean fogSaved;
   private static float envStart;
   private static float envEnd;
   private static float distStart;
   private static float distEnd;

   /** Чужой вид Voxy (3D-превью «Выделения» Material HUD) рисует свой кадр — на это время Voxy нужен. */
   private static boolean externalView;

   private VoxyRenderGate() {
   }

   /**
    * Чужой вид Voxy: Material HUD рисует им 3D-превью области и на время своего кадра зовёт это отражением (без
    * зависимости между модами) — иначе вывод Voxy вне карты отменён, и превью вышло бы пустым.
    */
   public static void externalView(boolean on) {
      externalView = on;
   }

   /**
    * Нужна ли сейчас картинка Voxy в игре. Стоит Bobby — мир рисует он, и Voxy нужен только 3D-виду карты или её 3D-окну;
    * Bobby нет — Voxy рисует мир как обычно, карта его не трогает ({@link VoxyPresence}).
    */
   public static boolean mapNeedsVoxy() {
      return !VoxyPresence.voxyOnlyForMap() || externalView || VoxyMapCameraController.isActive() || WindowMapState.rendering();
   }

   /** Пропустить ли этот кадр Voxy (вне карты работает раз в {@link #IDLE_FRAME_STRIDE} кадров). */
   public static boolean skipIdleFrame() {
      return !mapNeedsVoxy() && frame++ % IDLE_FRAME_STRIDE != 0;
   }

   public static void rememberFog(FogData data) {
      if (data != null) {
         envStart = data.environmentalStart;
         envEnd = data.environmentalEnd;
         distStart = data.renderDistanceStart;
         distEnd = data.renderDistanceEnd;
         fogSaved = true;
      }
   }

   public static void restoreFog(FogData data) {
      if (data != null && fogSaved && !mapNeedsVoxy()) {
         data.environmentalStart = envStart;
         data.environmentalEnd = envEnd;
         data.renderDistanceStart = distStart;
         data.renderDistanceEnd = distEnd;
      }

      fogSaved = false;
   }
}
