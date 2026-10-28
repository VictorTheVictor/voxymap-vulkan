package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MapLayers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Срез слоёв в 3D-карте: блок-сущности (сундуки, таблички и т.п.) выше среза не срезать — на время среза они не рисуются.
 * Сами чанки Sodium прячет {@link VoxyClientChunkRenderMixin}.
 */
@Pseudo
@Mixin(
   targets = {"net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer"},
   remap = false
)
public abstract class SodiumWorldRendererMixin {
   @Inject(method = "extractBlockEntities", at = @At("HEAD"), cancellable = true, require = 0)
   private void voxymapaddon$hideBlockEntitiesUnderLayers(CallbackInfo ci) {
      if (MapLayers.active() || dev.aell.voxymapaddon.client.map.MapViewState.foreign3D) {
         ci.cancel();
      }
   }
}
