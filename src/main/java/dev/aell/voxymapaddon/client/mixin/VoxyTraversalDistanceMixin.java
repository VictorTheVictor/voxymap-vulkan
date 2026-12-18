package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import me.cortex.voxy.client.core.rendering.hierachical.HierarchicalOcclusionTraverser;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Voxy's traversal skips every node whose nearest point is further than the render distance from the camera
 * (horizontally). The 3D map hangs its camera 1-8 km away from the point it looks at, so terrain around that point was
 * cut away and only a strip near the camera stayed. While the map is open the cut is turned off (Voxy reads a negative
 * distance as "no limit"); what is drawn is still bounded by the ring Voxy keeps loaded around the player.
 */
@Mixin(value = HierarchicalOcclusionTraverser.class, remap = false)
public abstract class VoxyTraversalDistanceMixin {
   @ModifyArg(
      method = "uploadUniform",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/system/MemoryUtil;memPutFloat(JF)V", ordinal = 1),
      index = 1,
      require = 0
   )
   private float voxymapaddon$noDistanceCutOnMap(float squaredDistance) {
      return VoxyMapCameraController.isActive() ? -1.0F : squaredDistance;
   }
}
