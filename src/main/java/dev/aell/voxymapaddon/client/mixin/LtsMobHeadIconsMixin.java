package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** LTS не собирает значки голов существ. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.MobHeadIcons"},
   remap = false
)
public abstract class LtsMobHeadIconsMixin {
   @Inject(
      method = {"learning()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
