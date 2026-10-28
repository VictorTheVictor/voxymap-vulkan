package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Миникарта пересчитывает плитку, только когда в её чанке что-то поменялось: блок, свет секции или сам чанк
 * (пришёл с сервера или подставлен из кэша Bobby).
 */
@Mixin(
   value = {ClientLevel.class},
   remap = false
)
public abstract class ClientLevelMinimapMixin {
   @Inject(
      method = {"sendBlockUpdated"},
      at = {@At("HEAD")},
      require = 0
   )
   private void voxymapaddon$minimapBlockChanged(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
      MinimapRenderer.blockChanged(pos.getX(), pos.getZ());
      dev.aell.voxymapaddon.client.map.Map2dEngine.blockChanged(pos.getX(), pos.getZ());
   }

   @Inject(
      method = {"setSectionDirtyWithNeighbors"},
      at = {@At("HEAD")},
      require = 0
   )
   private void voxymapaddon$minimapLightChanged(int sectionX, int sectionY, int sectionZ, CallbackInfo ci) {
      MinimapRenderer.markDirty(sectionX, sectionZ);
      dev.aell.voxymapaddon.client.map.Map2dEngine.chunkDirty(sectionX, sectionZ);
   }

   @Inject(
      method = {"onChunkLoaded"},
      at = {@At("HEAD")},
      require = 0
   )
   private void voxymapaddon$minimapChunkLoaded(ChunkPos pos, CallbackInfo ci) {
      MinimapRenderer.markDirty(pos.x(), pos.z());
      dev.aell.voxymapaddon.client.map.Map2dEngine.chunkDirty(pos.x(), pos.z());
   }
}
