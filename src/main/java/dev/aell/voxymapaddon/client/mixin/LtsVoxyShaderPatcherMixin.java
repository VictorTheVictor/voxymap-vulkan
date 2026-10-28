package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Шейдеры Voxy из LTS отдаются без правок: нужная нам правка ставится нашим патчером. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.VoxyShaderPatcher"},
   remap = false
)
public abstract class LtsVoxyShaderPatcherMixin {
   @Inject(
      method = {"patchSafely(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(String resource, String source, CallbackInfoReturnable<String> cir) {
      cir.setReturnValue(source);
   }

   @Inject(
      method = {"isSupported()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
