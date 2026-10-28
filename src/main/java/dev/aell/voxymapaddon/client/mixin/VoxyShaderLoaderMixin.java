package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyShaderPatcher;
import me.cortex.voxy.client.core.gl.shader.ShaderLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Правка шейдеров Voxy при загрузке. Приоритет ниже обычного — вставка применяется первой и выполняется первой: такая же
 * вставка VoxyMap LTS (если он стоит) отменяет загрузку сразу после своей, и при её первенстве наша правка не доходила
 * до шейдера (фокус и срез слоёв не работали).
 */
@Mixin(
   value = {ShaderLoader.class},
   remap = false,
   priority = 100
)
public abstract class VoxyShaderLoaderMixin {
   @Inject(
      method = {"parse"},
      at = {@At("RETURN")},
      cancellable = true,
      require = 0
   )
   private static void voxymapaddon$patchVoxyShaders(String resource, CallbackInfoReturnable<String> cir) {
      cir.setReturnValue(VoxyShaderPatcher.patchSafely(resource, (String)cir.getReturnValue()));
   }
}
