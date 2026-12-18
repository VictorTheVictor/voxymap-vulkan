package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.DimensionBackdrop;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 3D-карта другого измерения: небо как в показанном измерении (Незер — без неба, Энд — небо Энда). */
@Mixin(SkyRenderer.class)
public abstract class ForeignSkyMixin {
   @Inject(method = "extractRenderState", at = @At("RETURN"), require = 0)
   private void voxymapaddon$foreignSky(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
      DimensionType.Skybox skybox = DimensionBackdrop.skybox();
      if (skybox == null) {
         return;
      }

      state.skybox = skybox;
      state.hasSkyOccluder = false; // 26.4: тёмный диск под горизонтом стал «окклюдером неба»
      state.starBrightness = 0.0F;
      state.skyColor = new Vector3f(0.0F, 0.0F, 0.0F);
      state.endFlashIntensity = 0.0F;
   }
}
