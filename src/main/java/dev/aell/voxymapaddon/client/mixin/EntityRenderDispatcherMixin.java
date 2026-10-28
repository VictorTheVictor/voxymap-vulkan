package dev.aell.voxymapaddon.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.aell.voxymapaddon.client.map.MapLayers;
import dev.aell.voxymapaddon.client.map.MapPlayerScale;
import dev.aell.voxymapaddon.client.map.MobMarkerCache;
import dev.aell.voxymapaddon.client.map.RadarCategory;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * На 3D-карте камера висит в сотнях блоков: игроки и сущности отсекались бы по дальности прорисовки.
 * Пока 3D-карта открыта, игроки и включённые в радаре сущности рисуются без отсечения по дальности.
 */
@Mixin(
   value = {EntityRenderDispatcher.class},
   remap = false
)
public abstract class EntityRenderDispatcherMixin {
   @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
   private void voxymapaddon$alwaysRenderPlayersOnMap(Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTick, CallbackInfoReturnable<Boolean> cir) {
      if (!VoxyMapCameraController.isActive()) {
         return;
      }

      if (dev.aell.voxymapaddon.client.map.MapViewState.foreign3D) {
         // 3D другого измерения: сущности вокруг игрока к показанному миру не относятся
         cir.setReturnValue(false);
         return;
      }

      if (MapLayers.active() && entity.getY() > MapLayers.cutY()) {
         cir.setReturnValue(false);
         return;
      }

      VoxyMapSettings.Map3dEntities mode3d = VoxyMapSettings.map3dEntities();
      if (entity instanceof Player) {
         // скрытые щелчком в списке игроков или (для других игроков) выключенные в радаре — без модели на 3D-карте
         boolean self = entity == net.minecraft.client.Minecraft.getInstance().player;
         if (!mode3d.players() || VoxyMapSettings.playerHidden(entity.getUUID()) || (!self && !VoxyMapSettings.radarShows(RadarCategory.PLAYERS))) {
            cir.setReturnValue(false);
         } else if (!entity.isInvisible() && !entity.isSpectator()) {
            cir.setReturnValue(true);
         }
         return;
      }

      RadarCategory cat = MobMarkerCache.categoryOf(entity);
      if (cat != null) {
         if (!mode3d.mobs() || !VoxyMapSettings.radarShows(cat) || entity.isInvisible()) {
            cir.setReturnValue(false);
         } else {
            boolean inFrustum = frustum == null || frustum.isVisible(entity.getBoundingBox().inflate(16.0));
            cir.setReturnValue(inFrustum);
         }
      }
   }
}
