package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.DimensionBackdrop;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 3D-карта другого измерения: свет — как в показанном измерении. Карта освещения собирается по измерению, где стоит камера
 * игрока (Незер из обычного мира выходил при дневном небесном свете и без своего общего света).
 */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class ForeignLightmapMixin {
   @Shadow
   private boolean needsUpdate;

   /**
    * Игра пересчитывает освещение, только когда что-то поменялось; иначе в состоянии остаются прежние значения — после
    * показа чужого измерения это был его свет (помогала лишь смена времени карты). Сменилось измерение света — пересчёт.
    */
   @Inject(method = "extract", at = @At("HEAD"), require = 0)
   private void voxymapaddon$recomputeOnSwitch(LightmapRenderState state, float partialTick, CallbackInfo ci) {
      if (DimensionBackdrop.lightChanged()) {
         this.needsUpdate = true;
      }
   }

   @Inject(method = "extract", at = @At("RETURN"), require = 0)
   private void voxymapaddon$foreignLight(LightmapRenderState state, float partialTick, CallbackInfo ci) {
      DimensionBackdrop.applyLight(state);
   }
}
