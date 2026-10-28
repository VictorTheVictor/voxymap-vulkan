package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Плитки 2D-карты LTS не обновляются. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.Map2dTiles"},
   remap = false
)
public abstract class LtsMap2dTilesMixin {
   @Inject(
      method = {"chunkChanged(II)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(int chunkX, int chunkZ, CallbackInfo ci) {
      ci.cancel();
   }
}
