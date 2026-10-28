package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Окно-карта LTS не рисуется: Voxy и вид не переключаются. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.WindowMapRenderer"},
   remap = false
)
public abstract class LtsWindowMapRendererMixin {
   @Inject(
      method = {"rendering()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
