package dev.aell.voxymapaddon.client.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class HeadIconComposer {
   static final int MAX_SIZE = 48;
   static final int MIN_OPAQUE_ALPHA = 128;
   private static final double EDGE_TOLERANCE = 1.0E-4;

   private HeadIconComposer() {
   }

   static HeadIconComposer.Icon compose(List<HeadIconComposer.Quad> quads, int textureWidth, int textureHeight, int[] texture) {
      if (!quads.isEmpty() && textureWidth > 0 && textureHeight > 0) {
         double texelsPerUnit = texelsPerUnit(quads.getFirst(), textureWidth, textureHeight);
         if (texelsPerUnit > 0.0 && Double.isFinite(texelsPerUnit)) {
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;

            for (HeadIconComposer.Quad quad : quads) {
               for (int i = 0; i < 4; i++) {
                  minX = Math.min(minX, quad.xs()[i]);
                  minY = Math.min(minY, quad.ys()[i]);
                  maxX = Math.max(maxX, quad.xs()[i]);
                  maxY = Math.max(maxY, quad.ys()[i]);
               }
            }

            int width = clampSize((int)Math.round((maxX - minX) * texelsPerUnit));
            int height = clampSize((int)Math.round((maxY - minY) * texelsPerUnit));
            double scaleX = (double)width / (maxX - minX);
            double scaleY = (double)height / (maxY - minY);
            List<HeadIconComposer.Quad> backToFront = new ArrayList<>(quads);
            backToFront.sort(Comparator.comparingDouble(HeadIconComposer.Quad::depth).reversed());
            int[] out = new int[width * height];
            boolean any = false;

            for (HeadIconComposer.Quad quad : backToFront) {
               double determinant = quad.determinant();
               if (!(Math.abs(determinant) < 1.0E-9)) {
                  for (int py = 0; py < height; py++) {
                     double y = (py + 0.5) / scaleY + minY - quad.ys()[0];

                     for (int px = 0; px < width; px++) {
                        double x = (px + 0.5) / scaleX + minX - quad.xs()[0];
                        double s = (x * quad.edgeY(3) - y * quad.edgeX(3)) / determinant;
                        double t = (quad.edgeX(1) * y - quad.edgeY(1) * x) / determinant;
                        if (!(s < -1.0E-4) && !(s > 1.0001) && !(t < -1.0E-4) && !(t > 1.0001)) {
                           double u = quad.us()[0] + s * (quad.us()[1] - quad.us()[0]) + t * (quad.us()[3] - quad.us()[0]);
                           double v = quad.vs()[0] + s * (quad.vs()[1] - quad.vs()[0]) + t * (quad.vs()[3] - quad.vs()[0]);
                           int texelX = clamp((int)Math.floor(u * textureWidth), textureWidth);
                           int texelY = clamp((int)Math.floor(v * textureHeight), textureHeight);
                           int color = texture[texelY * textureWidth + texelX];
                           if (color >>> 24 >= 128) {
                              out[py * width + px] = color | 0xFF000000;
                              any = true;
                           }
                        }
                     }
                  }
               }
            }

            return any ? new HeadIconComposer.Icon(width, height, out) : null;
         } else {
            return null;
         }
      } else {
         return null;
      }
   }

   static double texelsPerUnit(HeadIconComposer.Quad quad, int textureWidth, int textureHeight) {
      double spatial = Math.hypot(quad.edgeX(1), quad.edgeY(1));
      double texels = Math.hypot((quad.us()[1] - quad.us()[0]) * textureWidth, (quad.vs()[1] - quad.vs()[0]) * textureHeight);
      return spatial == 0.0 ? 0.0 : texels / spatial;
   }

   private static int clampSize(int size) {
      return Math.max(1, Math.min(48, size));
   }

   private static int clamp(int value, int size) {
      return Math.max(0, Math.min(size - 1, value));
   }

   record Icon(int width, int height, int[] argb) {
   }

   record Quad(float[] xs, float[] ys, float[] us, float[] vs, float depth) {
      double edgeX(int to) {
         return this.xs[to] - this.xs[0];
      }

      double edgeY(int to) {
         return this.ys[to] - this.ys[0];
      }

      double determinant() {
         return this.edgeX(1) * this.edgeY(3) - this.edgeY(1) * this.edgeX(3);
      }
   }
}
