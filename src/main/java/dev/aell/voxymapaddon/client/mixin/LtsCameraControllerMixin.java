package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Камера карты LTS всегда выключена: камеру, туман, облака, погоду, частицы и звук ведёт наш код. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.VoxyMapCameraController"},
   remap = false
)
public abstract class LtsCameraControllerMixin {
   @Inject(
      method = {"isActive()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
