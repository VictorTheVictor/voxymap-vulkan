package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
   value = {WeatherEffectRenderer.class},
   remap = false
)
public abstract class WeatherEffectRendererMixin {
   @Inject(
      method = {"render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$hideWeather(CallbackInfo ci) {
      // вокруг далёкой камеры ванильные осадки не нужны: их рисует MapWeatherOverlay
      if (VoxyMapCameraController.isActive()) {
         ci.cancel();
      }
   }
}
