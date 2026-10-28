package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.gui.MapScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

public final class MapScreenshot {
   private static MapScreenshot.Phase phase = MapScreenshot.Phase.IDLE;
   private static boolean keepMarkers;
   private static boolean capturing;

   private MapScreenshot() {
   }

   public static synchronized boolean begin(boolean mapOpen, boolean keepMarkers) {
      if (!capturing && mapOpen) {
         if (phase == MapScreenshot.Phase.IDLE) {
            phase = MapScreenshot.Phase.HIDING;
            MapScreenshot.keepMarkers = keepMarkers;
         }

         return true;
      } else {
         return false;
      }
   }

   public static synchronized boolean afterGuiExtracted(boolean mapOpen) {
      if (phase == MapScreenshot.Phase.IDLE) {
         return false;
      } else if (!mapOpen) {
         phase = MapScreenshot.Phase.IDLE;
         return false;
      } else {
         phase = MapScreenshot.Phase.CAPTURE_DUE;
         return !keepMarkers;
      }
   }

   public static synchronized boolean markersOnlyFrame() {
      return phase == MapScreenshot.Phase.HIDING && keepMarkers;
   }

   public static synchronized boolean takeDueCapture(boolean mapOpen) {
      if (phase != MapScreenshot.Phase.CAPTURE_DUE) {
         return false;
      } else {
         phase = MapScreenshot.Phase.IDLE;
         return mapOpen;
      }
   }

   public static void captureIfDue(Minecraft minecraft) {
      if (takeDueCapture(isMapOpen(minecraft))) {
         capturing = true;

         try {
            Screenshot.grab(minecraft, false);
         } finally {
            capturing = false;
         }
      }
   }

   public static boolean isMapOpen(Minecraft minecraft) {
      return minecraft != null && minecraft.gui.screen() instanceof MapScreen;
   }

   static synchronized void resetForTest() {
      phase = MapScreenshot.Phase.IDLE;
      capturing = false;
   }

   private static enum Phase {
      IDLE,
      HIDING,
      CAPTURE_DUE;
   }
}
