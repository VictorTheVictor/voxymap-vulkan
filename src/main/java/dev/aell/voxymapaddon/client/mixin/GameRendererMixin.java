package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
   value = {GameRenderer.class},
   remap = false
)
public abstract class GameRendererMixin {
   @Inject(
      method = {"renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$hideHandInMap(@Coerce Object cameraRenderState, @Coerce Object playerRenderState, @Coerce Object targetView, CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) {
         ci.cancel();
      }
   }

   /** Фокус: край круга — на готовом кадре мира (с существами и частицами), до интерфейса. */
   @Inject(method = "renderLevel()V", at = @At("RETURN"), require = 0)
   private void voxymapaddon$focusEdge(CallbackInfo ci) {
      if (!dev.aell.voxymapaddon.client.map.FocusCompositor.inFrame()) {
         return;
      }

      try {
         com.mojang.blaze3d.pipeline.RenderTarget target = net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
         if (target.getColorTextureView() instanceof com.mojang.renderpearl.backend.opengl.GlTextureView view) {
            dev.aell.voxymapaddon.client.map.FocusCompositor.composite(view.glId(), target.width, target.height);
         } else {
            dev.aell.voxymapaddon.client.map.FocusCompositor.cancel();
         }
      } catch (RuntimeException | LinkageError e) {
         dev.aell.voxymapaddon.client.map.FocusCompositor.cancel();
      }
   }
}
