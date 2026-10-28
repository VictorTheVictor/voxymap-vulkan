package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** LTS не подменяет облака при сохранении options.txt. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.MapRenderSettingsGuard"},
   remap = false
)
public abstract class LtsMapRenderSettingsGuardMixin {
   @Inject(
      method = {"beforeOptionsSave(Lnet/minecraft/client/Options;)V", "afterOptionsSave(Lnet/minecraft/client/Options;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(net.minecraft.client.Options options, CallbackInfo ci) {
      ci.cancel();
   }
}
