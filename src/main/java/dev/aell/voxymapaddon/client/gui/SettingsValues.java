package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.map.GraphicsBackend;
import dev.aell.voxymapaddon.client.map.MapOverlay;
import dev.aell.voxymapaddon.client.map.MinimapOverlays;
import dev.aell.voxymapaddon.client.map.OreMaskController;
import dev.aell.voxymapaddon.client.map.VoxyMapSettings;
import dev.aell.voxymapaddon.client.map.VoxyShaderPatcher;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

final class SettingsValues {
   private SettingsValues() {
   }

   static boolean slimeSeedMissing() {
      return VoxyMapSettings.overlayShown(MapOverlay.SLIME_CHUNKS) && !MinimapOverlays.slimeSeedKnown(Minecraft.getInstance());
   }

   static String minimapZoomLabel() {
      double zoom = VoxyMapSettings.minimapPixelsPerBlock();
      return zoom == Math.rint(zoom) ? "x" + (int)zoom : "x" + zoom;
   }

   static String waypointRangeLabel() {
      VoxyMapSettings.WaypointRange range = VoxyMapSettings.waypointRange();
      return range.unlimited()
         ? Component.translatable("screen.voxymapaddon.settings.waypointrange.unlimited").getString()
         : Component.translatable("screen.voxymapaddon.waypoints.distance", new Object[]{range.blocks()}).getString();
   }

   static String diagnosticsKey() {
      if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
         return "screen.voxymapaddon.diagnostics.no_voxy";
      } else if (!GraphicsBackend.openGl()) {
         return "screen.voxymapaddon.diagnostics.vulkan";
      } else if (!VoxyShaderPatcher.isSupported()) {
         return "screen.voxymapaddon.diagnostics.shader_unsupported";
      } else {
         return !OreMaskController.isSupported() ? "screen.voxymapaddon.diagnostics.ore_mask_unsupported" : "screen.voxymapaddon.diagnostics.ok";
      }
   }
}
