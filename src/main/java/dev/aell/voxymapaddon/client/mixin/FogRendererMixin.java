package dev.aell.voxymapaddon.client.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.fog.FogRenderer.FogMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(
   value = {FogRenderer.class},
   remap = false
)
public abstract class FogRendererMixin {
   @Shadow(
      remap = false
   )
   private GpuBuffer emptyBuffer;

   @Inject(
      method = {"getBuffer"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$disableFogInMap(FogMode fogMode, CallbackInfoReturnable<GpuBufferSlice> cir) {
      if (VoxyMapCameraController.isActive() && VoxyMapSettings.fogSuppressionActive() && !VoxyMapSettings.smoothHorizon()) {
         cir.setReturnValue(this.emptyBuffer.slice(0L, FogRenderer.FOG_UBO_SIZE));
      }
   }

   /**
    * Плавный горизонт: вместо пустого буфера тумана (из-за него небесный диск не смешивался с цветом горизонта и
    * на границе оставалась жёсткая линия) гасим только туман по дальности. Дальность тумана неба остаётся ванильной,
    * поэтому небо переходит в цвет горизонта градиентом, как в обычной игре.
    */
   @Inject(
      method = {"setupFog"},
      at = {@At("RETURN")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$softHorizon(CallbackInfoReturnable<FogData> cir) {
      // 3D-карта другого измерения: цвет тумана и фона — как в нём (Незер, Энд)
      int foreign = dev.aell.voxymapaddon.client.map.DimensionBackdrop.fogColor();
      if (foreign >= 0 && cir.getReturnValue() != null && cir.getReturnValue().color != null) {
         cir.getReturnValue().color.set((foreign >> 16 & 0xFF) / 255.0F, (foreign >> 8 & 0xFF) / 255.0F, (foreign & 0xFF) / 255.0F, 1.0F);
      }

      if (VoxyMapCameraController.isActive() && VoxyMapSettings.fogSuppressionActive() && VoxyMapSettings.smoothHorizon()) {
         FogData data = cir.getReturnValue();
         if (data != null) {
            data.environmentalStart = data.renderDistanceStart = 1.0E7F;
            data.environmentalEnd = data.renderDistanceEnd = 2.0E7F;
            data.cloudEnd = Math.max(data.cloudEnd, 2.0E7F);
         }
      }
   }
}
