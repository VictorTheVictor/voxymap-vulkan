package dev.aell.voxymapaddon.client.gui;

final class MapProjection {
   private static final double NEAR_PLANE = 0.1;
   private static final double MAX_PROJECTED_COORDINATE = 1000000.0;

   private MapProjection() {
   }

   static MapProjection.Point project(
      double worldX,
      double worldY,
      double worldZ,
      double cameraX,
      double cameraY,
      double cameraZ,
      double forwardX,
      double forwardY,
      double forwardZ,
      double rightX,
      double rightZ,
      double upX,
      double upY,
      double upZ,
      double tanX,
      double tanY,
      int viewportWidth,
      int viewportHeight
   ) {
      double relativeX = worldX - cameraX;
      double relativeY = worldY - cameraY;
      double relativeZ = worldZ - cameraZ;
      double depth = relativeX * forwardX + relativeY * forwardY + relativeZ * forwardZ;
      if (!(depth <= 0.1) && Double.isFinite(depth)) {
         double horizontal = relativeX * rightX + relativeZ * rightZ;
         double vertical = relativeX * upX + relativeY * upY + relativeZ * upZ;
         double screenX = viewportWidth * 0.5 * (1.0 - horizontal / (depth * tanX));
         double screenY = viewportHeight * 0.5 * (1.0 - vertical / (depth * tanY));
         if (Double.isFinite(screenX) && Double.isFinite(screenY)) {
            screenX = clamp(screenX, -1000000.0, 1000000.0);
            screenY = clamp(screenY, -1000000.0, 1000000.0);
            return new MapProjection.Point((int)Math.round(screenX), (int)Math.round(screenY), (float)screenX, (float)screenY);
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static double[] clipLine(double x1, double y1, double x2, double y2, int viewportWidth, int viewportHeight) {
      double dx = x2 - x1;
      double dy = y2 - y1;
      double t0 = 0.0;
      double t1 = 1.0;
      double[] p = new double[]{-dx, dx, -dy, dy};
      double[] q = new double[]{x1 + 2.0, viewportWidth + 2.0 - x1, y1 + 2.0, viewportHeight + 2.0 - y1};

      for (int i = 0; i < 4; i++) {
         if (p[i] == 0.0) {
            if (q[i] < 0.0) {
               return null;
            }
         } else {
            double ratio = q[i] / p[i];
            if (p[i] < 0.0) {
               if (ratio > t1) {
                  return null;
               }

               t0 = Math.max(t0, ratio);
            } else {
               if (ratio < t0) {
                  return null;
               }

               t1 = Math.min(t1, ratio);
            }
         }
      }

      double clippedX1 = x1 + t0 * dx;
      double clippedY1 = y1 + t0 * dy;
      double clippedX2 = x1 + t1 * dx;
      double clippedY2 = y1 + t1 * dy;
      double maxSpan = 2.0 * Math.hypot(viewportWidth, viewportHeight) + 64.0;
      return !(Math.abs(clippedX2 - clippedX1) > maxSpan) && !(Math.abs(clippedY2 - clippedY1) > maxSpan)
         ? new double[]{clippedX1, clippedY1, clippedX2, clippedY2}
         : null;
   }

   private static double clamp(double value, double min, double max) {
      return Math.max(min, Math.min(max, value));
   }

   record Point(int x, int y, float fx, float fy) {
      Point(int x, int y) {
         this(x, y, x, y);
      }
   }
}
