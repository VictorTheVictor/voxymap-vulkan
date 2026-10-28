package dev.aell.voxymapaddon.client.map;

import net.minecraft.client.Minecraft;

/** Сколько пикселей интерфейса по высоте занимает игрок (1.8 блока) в точке (x, y, z) на 3D-карте. */
public final class MapPlayerScale {
   private static final double PLAYER_HEIGHT = 1.8;
   /** Модель на 3D-карте всегда в настоящем размере; меньше этого (пикселей интерфейса по высоте) вместо неё рисуется плоский значок. */
   public static final double MIN_PIXELS = 12.0;

   private MapPlayerScale() {
   }

   public static double pixels(double x, double y, double z) {
      double dx = x - VoxyMapCameraController.cameraX();
      double dy = y - VoxyMapCameraController.cameraY();
      double dz = z - VoxyMapCameraController.cameraZ();
      double distance = Math.max(0.01, Math.sqrt(dx * dx + dy * dy + dz * dz));
      int screen = Math.max(1, Minecraft.getInstance().getWindow().getGuiScaledHeight());
      double visible = 2.0 * distance * Math.tan(Math.toRadians(VoxyMapCameraController.fov()) * 0.5);
      return PLAYER_HEIGHT * screen / visible;
   }
}
