package dev.aell.voxymapaddon.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Настройки LTS: без подмены времени суток, погоды и тумана. */
@Pseudo
@Mixin(
   targets = {"com.voxymap.client.map.VoxyMapSettings"},
   remap = false
)
public abstract class LtsSettingsMixin {
   @Inject(
      method = {"activeMapLightingOverride()Lcom/voxymap/client/map/VoxyMapSettings$TimeOfDay;"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute0(CallbackInfoReturnable<Object> cir) {
      cir.setReturnValue(null);
   }

   @Inject(
      method = {"activeMapWeatherOverride()Lcom/voxymap/client/map/VoxyMapSettings$MapWeather;"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute1(CallbackInfoReturnable<Object> cir) {
      cir.setReturnValue(null);
   }

   @Inject(
      method = {"fogSuppressionActive()Z"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private static void lts$mute2(CallbackInfoReturnable<Boolean> cir) {
      cir.setReturnValue(false);
   }
}
