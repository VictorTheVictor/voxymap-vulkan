package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(
   value = {Level.class},
   remap = false
)
public abstract class LevelMixin {
   /** Погода 3D-карты по настройке «Погода» (только клиентский мир, только пока карта открыта); null — как в игре. */
   private VoxyMapSettings.MapWeather voxymapaddon$mapWeather() {
      return ((Object)this) instanceof ClientLevel ? VoxyMapSettings.activeMapWeatherOverride() : null;
   }

   private VoxyMapSettings.TimeOfDay voxymapaddon$activeTimeOfDayOverride() {
      return ((Object)this) instanceof ClientLevel ? VoxyMapSettings.activeMapLightingOverride() : null;
   }

   @Inject(
      method = {"isDarkOutside"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$overrideMapDarkness(CallbackInfoReturnable<Boolean> cir) {
      VoxyMapSettings.TimeOfDay mode = this.voxymapaddon$activeTimeOfDayOverride();
      if (mode != null) {
         cir.setReturnValue(mode.isDark());
      }
   }

   @Inject(
      method = {"getSkyDarken"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$overrideMapSkyDarken(CallbackInfoReturnable<Integer> cir) {
      VoxyMapSettings.TimeOfDay mode = this.voxymapaddon$activeTimeOfDayOverride();
      if (mode != null) {
         cir.setReturnValue(mode.skyDarken());
      }
   }

   @Inject(
      method = {"getOverworldClockTime", "getDefaultClockTime"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$overrideMapClockTime(CallbackInfoReturnable<Long> cir) {
      VoxyMapSettings.TimeOfDay mode = this.voxymapaddon$activeTimeOfDayOverride();
      if (mode != null) {
         cir.setReturnValue(mode.clockTicks());
      }
   }

   @Inject(
      method = {"getRainLevel"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$clearRainForMap(float partialTick, CallbackInfoReturnable<Float> cir) {
      VoxyMapSettings.MapWeather weather = this.voxymapaddon$mapWeather();
      if (weather != null) {
         cir.setReturnValue(weather.rain());
      }
   }

   @Inject(
      method = {"getThunderLevel"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$clearThunderForMap(float partialTick, CallbackInfoReturnable<Float> cir) {
      VoxyMapSettings.MapWeather weather = this.voxymapaddon$mapWeather();
      if (weather != null) {
         cir.setReturnValue(weather.thunder());
      }
   }

   @Inject(
      method = {"isRaining"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$clearRainingStateForMap(CallbackInfoReturnable<Boolean> cir) {
      VoxyMapSettings.MapWeather weather = this.voxymapaddon$mapWeather();
      if (weather != null) {
         cir.setReturnValue(weather.rain() > 0.2F);
      }
   }

   @Inject(
      method = {"isThundering"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$clearThunderingStateForMap(CallbackInfoReturnable<Boolean> cir) {
      VoxyMapSettings.MapWeather weather = this.voxymapaddon$mapWeather();
      if (weather != null) {
         cir.setReturnValue(weather.thunder() > 0.9F);
      }
   }
}
