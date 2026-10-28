package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(
   value = {Camera.class},
   remap = false
)
public abstract class CameraMixin {
   @Shadow(
      remap = false
   )
   private boolean detached;
   @Shadow(
      remap = false
   )
   private float fov;
   @Shadow(
      remap = false
   )
   private float hudFov;
   @Shadow(
      remap = false
   )
   private float depthFar;

   @Shadow(
      remap = false
   )
   protected abstract void setPosition(double var1, double var3, double var5);

   @Shadow(
      remap = false
   )
   protected abstract void setRotation(float var1, float var2);

   @Inject(
      method = {"update"},
      at = {@At("RETURN")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$useMapCamera(DeltaTracker deltaTracker, CallbackInfo ci) {
      this.voxymapaddon$applyMapCamera();
   }

   @ModifyArg(
      method = {"update"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/Camera;setupPerspective(FFFFF)V"
      )},
      index = 2,
      remap = false,
      require = 0
   )
   private float voxymapaddon$useMapProjectionFov(float original) {
      return VoxyMapCameraController.isActive() ? VoxyMapCameraController.fov() : original;
   }

   /**
    * Камера 3D-карты висит от 1024 блоков и дальше (масштаб — сужением угла), а игра режет всё своё (сущности, крышку среза)
    * по дальней границе 4×дальность прорисовки. Пока карта открыта, граница отодвигается за всю видимую область.
    */
   @ModifyArg(
      method = {"update"},
      at = @At(
         value = "INVOKE",
         target = "Lnet/minecraft/client/Camera;setupPerspective(FFFFF)V"
      ),
      index = 1,
      remap = false,
      require = 0
   )
   private float voxymapaddon$useMapDepthFar(float original) {
      return VoxyMapCameraController.isActive() ? Math.max(original, voxymapaddon$mapDepthFar()) : original;
   }

   private static float voxymapaddon$mapDepthFar() {
      double dx = VoxyMapCameraController.cameraX() - VoxyMapCameraController.centerX();
      double dy = VoxyMapCameraController.cameraY() - VoxyMapCameraController.centerY();
      double dz = VoxyMapCameraController.cameraZ() - VoxyMapCameraController.centerZ();
      return (float)Math.min(262144.0, Math.sqrt(dx * dx + dy * dy + dz * dz) * 4.0 + 8192.0);
   }

   private void voxymapaddon$applyMapCamera() {
      if (VoxyMapCameraController.isActive()) {
         this.detached = true;
         this.depthFar = Math.max(this.depthFar, voxymapaddon$mapDepthFar());
         this.fov = VoxyMapCameraController.fov();
         this.hudFov = VoxyMapCameraController.fov();
         this.setPosition(VoxyMapCameraController.cameraX(), VoxyMapCameraController.cameraY(), VoxyMapCameraController.cameraZ());
         this.setRotation(VoxyMapCameraController.cameraYaw(), VoxyMapCameraController.cameraPitch());
      }
   }
}
