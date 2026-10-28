package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MapRenderSettingsGuard;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
   value = {Options.class},
   remap = false
)
/** При сохранении options.txt подставляет настоящее значение облаков вместо «выкл» от карты. */
public abstract class OptionsMixin {
   @Inject(
      method = {"save"},
      at = {@At("HEAD")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$saveTheRealCloudSetting(CallbackInfo ci) {
      MapRenderSettingsGuard.beforeOptionsSave((Options)(Object)this);
   }

   @Inject(
      method = {"save"},
      at = {@At("RETURN")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$keepCloudsOffOnTheMap(CallbackInfo ci) {
      MapRenderSettingsGuard.afterOptionsSave((Options)(Object)this);
   }
}
