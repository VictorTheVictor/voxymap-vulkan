package dev.aell.voxymapaddon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import me.cortex.voxy.client.core.NormalRenderPipeline;
import org.lwjgl.opengl.GL30C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Туман и затухание дальних секций Voxy зашиты в шейдер при создании пайплайна (HAS_FOG / HAS_FADE),
 * поэтому подмена настройки Voxy на лету их не отключает. Шейдер выключает туман при fogColour.a == 0,
 * а затухание — при fadeParams.x == 0; на открытой карте подставляем именно это.
 */
@Mixin(
   value = {NormalRenderPipeline.class},
   remap = false
)
public abstract class VoxyNormalPipelineFogMixin {
   @WrapOperation(
      method = {"finish"},
      at = {@At(
         value = "INVOKE",
         target = "Lorg/lwjgl/opengl/GL30C;glUniform4f(IFFFF)V"
      ), @At(
         value = "INVOKE",
         target = "Lme/cortex/voxy/client/core/gl/vgl/VGL;glUniform4f(IFFFF)V"
      )},
      require = 0
   )
   private void voxymapaddon$noFogOnMap(int location, float x, float y, float z, float w, Operation<Void> original) {
      if (VoxyMapCameraController.isActive() && VoxyMapSettings.fogSuppressionActive()) {
         if (location == 5) {
            w = 0.0F;
         } else if (location == 6) {
            x = 0.0F;
         }
      }

      original.call(new Object[]{location, x, y, z, w});
   }
}
