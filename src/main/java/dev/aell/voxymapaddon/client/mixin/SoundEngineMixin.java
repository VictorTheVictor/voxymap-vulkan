package dev.aell.voxymapaddon.client.mixin;

import com.mojang.blaze3d.audio.ListenerTransform;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(
   value = {SoundEngine.class},
   remap = false
)
/** Пока открыта 3D-карта, слушатель звука — у игрока, а не у далёкой камеры. */
public abstract class SoundEngineMixin {
   @ModifyVariable(
      method = {"updateSource"},
      at = {@At("STORE")},
      ordinal = 0,
      remap = false,
      require = 0
   )
   private ListenerTransform voxymapaddon$listenFromThePlayerOnTheMap(ListenerTransform transform) {
      if (!VoxyMapCameraController.isActive()) {
         return transform;
      } else {
         Entity entity = Minecraft.getInstance().getCameraEntity();
         return entity == null ? transform : new ListenerTransform(entity.getEyePosition(), entity.getViewVector(1.0F), entity.getUpVector(1.0F));
      }
   }
}
