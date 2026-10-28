package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyRenderGate;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Игровой туман до вмешательства Voxy (приоритет ниже, чем у Voxy, — выполняется раньше его). Пока 3D-карта закрыта,
 * {@link FogAfterVoxyMixin} возвращает эти значения: Voxy не должен влиять на игру.
 */
@Mixin(
   value = {FogRenderer.class},
   priority = 500,
   remap = false
)
public abstract class FogBeforeVoxyMixin {
   @Inject(method = "setupFog", at = @At("RETURN"), remap = false, require = 0)
   private void voxymapaddon$rememberGameFog(CallbackInfoReturnable<FogData> cir) {
      VoxyRenderGate.rememberFog(cir.getReturnValue());
   }
}
