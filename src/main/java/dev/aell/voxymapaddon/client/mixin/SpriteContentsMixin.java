package dev.aell.voxymapaddon.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.aell.voxymapaddon.client.map.SpriteReadLock;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(
   value = {SpriteContents.class},
   remap = false
)
/** Закрытие спрайта ждёт читателей цвета (перезагрузка ресурсов не должна освободить картинку под ними). */
public abstract class SpriteContentsMixin {
   @WrapMethod(
      method = {"close"},
      remap = false,
      require = 0
   )
   private void voxymapaddon$waitForColourReaders(Operation<Void> original) {
      SpriteReadLock.LOCK.writeLock().lock();

      try {
         original.call(new Object[0]);
      } finally {
         SpriteReadLock.LOCK.writeLock().unlock();
      }
   }
}
