package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Увеличение и скрытие существ на карте LTS выключены. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.MapEntityScale"},
   remap = false
)
public abstract class LtsMapEntityScaleMixin {
   @Inject(
      method = {"shown(Lnet/minecraft/world/entity/Entity;)Z", "hiddenOnMap(Lnet/minecraft/world/entity/Entity;)Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(net.minecraft.world.entity.Entity entity, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
