package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Правка тумана шейдерпаков из LTS выключена. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.ShaderPackFogPatcher"},
   remap = false
)
public abstract class LtsShaderPackFogPatcherMixin {
   @Inject(
      method = {"handles(Ljava/lang/String;)Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(String path, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }

   @Inject(
      method = {"patchSafely(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(String path, String source, CallbackInfoReturnable<String> cir) {
      cir.setReturnValue(source);
   }
}
