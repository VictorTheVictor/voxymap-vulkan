package dev.aell.voxymapaddon.client.mixin;

import dev.aell.voxymapaddon.client.map.MapScreenshot;
import dev.aell.voxymapaddon.client.map.MinimapRenderer;
import dev.aell.voxymapaddon.client.map.VoxyMapCameraController;
import dev.aell.voxymapaddon.client.map.WaypointLabels;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(
   targets = {"net.minecraft.client.gui.Hud"},
   remap = false
)
public abstract class HudMixin {
   @Inject(
      method = {"extractCrosshair"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$hideCrosshair(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) {
         ci.cancel();
      }
   }

   /** Под картой игровой интерфейс не нужен: здоровье, голод, броня, опыт, подпись предмета и значки эффектов. */
   @Inject(
      method = {"extractHotbarAndDecorations", "extractSelectedItemName", "extractEffects"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$hidePlayerBars(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) {
         ci.cancel();
      }
   }

   @Inject(
      method = {"extractItemHotbar"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$hideHotbar(CallbackInfo ci) {
      if (VoxyMapCameraController.isActive()) {
         ci.cancel();
      }
   }

   @Inject(
      method = {"extractRenderState"},
      at = {@At("HEAD")},
      cancellable = true,
      remap = false,
      require = 0
   )
   private void voxymapaddon$hideHudForMarkerScreenshot(GuiGraphicsExtractor g, DeltaTracker deltaTracker, CallbackInfo ci) {
      if (MapScreenshot.markersOnlyFrame()) {
         ci.cancel();
      }
   }

   @Inject(
      method = {"extractRenderState"},
      at = {@At("HEAD")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$extractWaypointLabels(GuiGraphicsExtractor g, DeltaTracker deltaTracker, CallbackInfo ci) {
      WaypointLabels.extract(g, Minecraft.getInstance());
   }

   @Inject(
      method = {"extractRenderState"},
      at = {@At("TAIL")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$extractRoute(GuiGraphicsExtractor g, DeltaTracker deltaTracker, CallbackInfo ci) {
      // карточка маршрута: в F1 её прячет сам RouteHud, на кадре со снимком карты — здесь
      if (!MapScreenshot.markersOnlyFrame()) {
         dev.aell.voxymapaddon.client.nav.RouteHud.extract(g, Minecraft.getInstance());
      }
   }

   @Inject(
      method = {"extractRenderState"},
      at = {@At("TAIL")},
      remap = false,
      require = 0
   )
   private void voxymapaddon$extractMinimap(GuiGraphicsExtractor g, DeltaTracker deltaTracker, CallbackInfo ci) {
      MinimapRenderer.extract(g, Minecraft.getInstance());
   }
}
