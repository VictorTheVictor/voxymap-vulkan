package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Скрытие существ за рельефом на карте LTS выключено. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.MapEntityOcclusion"},
   remap = false
)
public abstract class LtsMapEntityOcclusionMixin {
   @Inject(
      method = {"visible(Lnet/minecraft/world/entity/Entity;)Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(net.minecraft.world.entity.Entity entity, CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(true);
   }
}
