package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MapViewState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 3D-карта другого измерения: размещения Litematica (рамки, голограммы блоков и сущностей, подсветка ошибок) — из мира,
 * где стоит игрок, и над показанным измерением им не место (схема из обычного мира висела над Эндом).
 */
@Pseudo
@Mixin(targets = "fi.dy.masa.litematica.render.LitematicaRenderer", remap = false)
public abstract class LitematicaForeignMixin {
   @Inject(
      method = {
         "renderBoxes", "renderSchematicOverlays", "piecewiseDrawBlockLayerGroup", "piecewiseRenderEntities", "renderSchematicVerifierMismatches",
         "renderSchematicRebuildTargetingOverlay"
      },
      at = @At("HEAD"),
      cancellable = true,
      require = 0
   )
   private void voxymapaddon$hideInForeignView(CallbackInfo ci) {
      if (MapViewState.foreign3D) {
         MapViewState.litematicaHidden.incrementAndGet();
         ci.cancel();
      }
   }
}
