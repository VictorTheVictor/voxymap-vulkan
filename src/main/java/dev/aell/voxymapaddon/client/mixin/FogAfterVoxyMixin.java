package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyRenderGate;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Туман после Voxy (приоритет выше — выполняется позже его): вне 3D-карты — снова игровой. */
@Mixin(
   value = {FogRenderer.class},
   priority = 2000,
   remap = false
)
public abstract class FogAfterVoxyMixin {
   @Inject(method = "setupFog", at = @At("RETURN"), remap = false, require = 0)
   private void voxymapaddon$restoreGameFog(CallbackInfoReturnable<FogData> cir) {
      VoxyRenderGate.restoreFog(cir.getReturnValue());
   }
}
