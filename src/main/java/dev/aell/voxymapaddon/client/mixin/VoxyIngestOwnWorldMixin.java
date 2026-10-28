package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.bobby.ForeignVoxyView;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.service.VoxelIngestService;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Изменённые секции у игрока Voxy (через вставку в Sodium) пишет в мир своей системы отрисовки, а не в мир игрока. Пока
 * 3D-карта показывает другое измерение ({@link ForeignVoxyView}), это хранилище показанного мира — туда попадали куски
 * мира игрока (кусок обычного мира посреди Энда). Такие записи уводятся в хранилище мира игрока.
 */
@Mixin(value = VoxelIngestService.class, remap = false)
public abstract class VoxyIngestOwnWorldMixin {
   @Inject(
      method = "rawIngest(Lme/cortex/voxy/common/world/WorldEngine;Lnet/minecraft/world/level/chunk/LevelChunkSection;IIILnet/minecraft/world/level/chunk/DataLayer;Lnet/minecraft/world/level/chunk/DataLayer;)Z",
      at = @At("HEAD"),
      cancellable = true,
      require = 0
   )
   private static void voxymapaddon$ingestIntoOwnWorld(
      WorldEngine engine, LevelChunkSection section, int x, int y, int z, DataLayer blockLight, DataLayer skyLight, CallbackInfoReturnable<Boolean> cir
   ) {
      WorldEngine own = ForeignVoxyView.ownEngineInsteadOf(engine);
      if (own != engine) {
         cir.setReturnValue(own != null && VoxelIngestService.rawIngest(own, section, x, y, z, blockLight, skyLight));
      }
   }
}
