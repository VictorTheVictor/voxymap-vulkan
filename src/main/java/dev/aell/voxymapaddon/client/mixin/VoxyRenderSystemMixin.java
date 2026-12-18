package dev.aell.voxymapaddon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.WindowMapRenderer;
import me.cortex.voxy.client.core.VoxyRenderSystem;
import me.cortex.voxy.client.core.rendering.RenderDistanceTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(
   value = {VoxyRenderSystem.class},
   remap = false
)
public abstract class VoxyRenderSystemMixin {
   @WrapOperation(
      method = {"renderOpaque"},
      at = {@At(
         value = "INVOKE",
         target = "Lme/cortex/voxy/client/core/rendering/RenderDistanceTracker;setCenterAndProcess(DD)Z"
      )},
      require = 0
   )
   private boolean voxymapaddon$keepLoadCentreOnPlayer(RenderDistanceTracker tracker, double x, double z, Operation<Boolean> original) {
      if (WindowMapRenderer.rendering()) {
         return false;
      }

      // The full 3D map moves Voxy's camera 1-8 km away from the point it looks at. Voxy centres its loaded ring on
      // that camera, so terrain showed only in a strip near the camera and the ring around the player unloaded
      // (to be rebuilt when the map closed). While the map is open, the ring stays centred on the player.
      if (VoxyMapCameraController.isActive()) {
         net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
         if (mc.player != null) {
            return (Boolean)original.call(new Object[]{tracker, mc.player.getX(), mc.player.getZ()});
         }
      }

      return (Boolean)original.call(new Object[]{tracker, x, z});
   }

   /** Вне 3D-карты Voxy ничего не выводит и обновляет картинку лишь раз в несколько кадров (держит её свежей для карты). */
   @org.spongepowered.asm.mixin.injection.Inject(method = "renderOpaque", at = @org.spongepowered.asm.mixin.injection.At("HEAD"), cancellable = true, require = 0)
   private void voxymapaddon$idleOutsideMap(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
      if (dev.aell.voxymapaddon.client.map.VoxyRenderGate.skipIdleFrame()) {
         ci.cancel();
      }
   }

   /** Самотест сравнивает с исправлением и без: -Dvoxymap.nearFix=false — как у самого Voxy. */
   private static final boolean voxymapaddon$NEAR_FIX_OFF = "false".equals(System.getProperty("voxymap.nearFix"));
   private static boolean voxymapaddon$nearLogged;

   /**
    * Мигание 3D-карты: при выключенных чанках Sodium (3D-карта их выключает) Voxy ставит ближнюю плоскость 0.1 блока при
    * дальней ~48 тыс., а буфер глубины у него 24-битный. С камеры карты (1000+ блоков) соседние грани различались по
    * глубине лишь через 1–5 блоков и при каждом сдвиге камеры спорили, какая впереди. Для камеры карты подменяется только
    * значение ближней плоскости (второе присваивание переменной near в Voxy) — ничего из самой матрицы не повторяется.
    * Только для сборок Voxy, где плоскости считаются внутри computeProjectionMat (до 5bf3335): в новых near и far
    * приходят параметрами, а второе присваивание near — это обмен плоскостей при обратной глубине, и подмена там
    * ставила дальнюю плоскость в 0.1 блока (вместо рельефа одно небо).
    */
   @ModifyVariable(
      method = "computeProjectionMat(Lme/cortex/voxy/client/core/RenderProperties;Lorg/joml/Matrix4fc;F)Lorg/joml/Matrix4f;",
      at = @At(value = "STORE", ordinal = 1), name = "near", require = 0
   )
   private static float voxymapaddon$mapNearPlane(float near) {
      return voxymapaddon$nearFor(near);
   }

   /** Новые сборки Voxy (с 5bf3335): ближняя плоскость передаётся в computeProjectionMat третьим аргументом. */
   @ModifyArg(
      method = "setupViewport",
      at = @At(
         value = "INVOKE",
         target = "Lme/cortex/voxy/client/core/VoxyRenderSystem;computeProjectionMat(Lme/cortex/voxy/client/core/RenderProperties;Lorg/joml/Matrix4fc;FF)Lorg/joml/Matrix4f;"
      ),
      index = 2, require = 0
   )
   private float voxymapaddon$mapNearPlaneArg(float near) {
      return voxymapaddon$nearFor(near);
   }

   private static float voxymapaddon$nearFor(float near) {
      if (!VoxyMapCameraController.isActive() || voxymapaddon$NEAR_FIX_OFF) {
         return near;
      }

      float mapNear = VoxyMapCameraController.depthNear();
      if (!voxymapaddon$nearLogged) {
         voxymapaddon$nearLogged = true;
         dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.info("[VoxyMap] 3D map: Voxy near plane {} (instead of {})", mapNear, near);
      }

      return mapNear;
   }
}
