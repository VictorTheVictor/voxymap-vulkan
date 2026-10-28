package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.FocusCompositor;
import me.cortex.voxy.client.core.NormalRenderPipeline;
import me.cortex.voxy.client.core.gl.GlTexture;
import me.cortex.voxy.client.core.rendering.Viewport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Фокус: блоки «спереди» возвращаются в итоговую текстуру Voxy — до того, как Voxy наложит её (с туманом) на кадр игры. */
@Mixin(value = NormalRenderPipeline.class, remap = false)
public abstract class VoxyNormalPipelineFocusMixin {
   @Shadow
   private GlTexture colourSSAOTex;

   @Inject(method = "finish", at = @At("HEAD"), require = 0)
   private void voxymapaddon$focusOccluders(Viewport<?> viewport, int depth, int target, int width, int height, CallbackInfo ci) {
      if (this.colourSSAOTex != null) {
         FocusCompositor.compositeVoxy(this.colourSSAOTex.id);
      }
   }
}
