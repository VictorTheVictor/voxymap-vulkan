package dev.aell.voxymapaddon.client.mixin;

import com.google.common.collect.ImmutableList;
import dev.aell.voxymapaddon.client.map.ShaderPackFogPatcher;
import java.util.Arrays;
import net.irisshaders.iris.shaderpack.include.AbsolutePackPath;
import net.irisshaders.iris.shaderpack.include.IncludeProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(
   value = {IncludeProcessor.class},
   remap = false
)
public abstract class IrisIncludeProcessorMixin {
   @Inject(
      method = {"getIncludedFile"},
      at = {@At("RETURN")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$removeMapFog(AbsolutePackPath path, CallbackInfoReturnable<ImmutableList<String>> cir) {
      ImmutableList<String> lines = (ImmutableList<String>)cir.getReturnValue();
      String pathString = path.getPathString();
      if (lines != null && ShaderPackFogPatcher.handles(pathString)) {
         String source = String.join("\n", lines);
         String patched = ShaderPackFogPatcher.patchSafely(pathString, source);
         if (!patched.equals(source)) {
            cir.setReturnValue(ImmutableList.copyOf(Arrays.asList(patched.split("\n", -1))));
         }
      }
   }
}
