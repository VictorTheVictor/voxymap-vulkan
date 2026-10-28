package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Затвор Voxy в LTS всегда открыт, туман не трогает. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.VoxyRenderGate"},
   remap = false
)
public abstract class LtsVoxyRenderGateMixin {
   @Inject(
      method = {"voxyVisible()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(true);
   }

   @Inject(
      method = {"skipHiddenFrame()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }

   @Inject(
      method = {"rememberFog(Lnet/minecraft/client/renderer/fog/FogData;)V", "restoreFog(Lnet/minecraft/client/renderer/fog/FogData;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute2(net.minecraft.client.renderer.fog.FogData fog, CallbackInfo ci) {
      ci.cancel();
   }
}
