package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MapViewState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Рамки размещений, выделения и подсветка ошибок Litematica: их рисует обработчик кадра Litematica напрямую через
 * {@code OverlayRenderer}, мимо {@link LitematicaForeignMixin}. В 3D другого измерения — не рисуются.
 */
@Pseudo
@Mixin(targets = {"fi.dy.masa.litematica.render.OverlayRenderer", "fi.dy.masa.litematica.event.RenderHandler"}, remap = false)
public abstract class LitematicaOverlayForeignMixin {
   @Inject(
      method = {"renderBoxes", "renderSchematicVerifierMismatches", "renderSchematicRebuildTargetingOverlay", "onRenderWorldLast"},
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
