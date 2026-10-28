package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MapLayers;
import me.cortex.voxy.client.VoxyClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Срез слоёв в 3D-карте: обычные чанки Sodium срезать нельзя (шейдер чужой), поэтому на время среза включается
 * штатный режим Voxy «без чанков Sodium»: Voxy рисует свою геометрию сам (у неё срез попиксельный), Sodium — ничего.
 * Отменять сам проход Sodium нельзя: Voxy рисуется изнутри него, и карта пропадала целиком.
 */
@Mixin(
   value = {VoxyClient.class},
   remap = false
)
public abstract class VoxyClientChunkRenderMixin {
   @Inject(method = "disableSodiumChunkRender", at = @At("HEAD"), cancellable = true, require = 0)
   private static void voxymapaddon$voxyOnlyUnderLayers(CallbackInfoReturnable<Boolean> cir) {
      // и в 3D другого измерения: чанки Sodium — из мира игрока, поверх показанного мира им не место
      if (MapLayers.active() || dev.aell.voxymapaddon.client.map.MapViewState.foreign3D) {
         cir.setReturnValue(true);
      }
   }
}
