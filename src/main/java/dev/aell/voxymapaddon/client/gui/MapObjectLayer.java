package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.objects.MapObject;
import dev.aell.voxymapaddon.client.objects.ObjectSize;
import dev.aell.voxymapaddon.client.ui.Shape;
import dev.aell.voxymapaddon.client.ui.Ui;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Draws map objects: a dot (unless hidden) and a name whose size and opacity follow the zoom where the object is, so
 * a town shows from high up and fades out once its houses fill the screen. A name can also run along a curve from
 * point A to point B, bending through C, the way maps letter a mountain range.
 */
final class MapObjectLayer {
   /** Screen position of a world point, or null when it is behind the camera. */
   interface Projector {
      float[] project(double x, double y, double z);
   }

   private static final int SAMPLES = 48;
   /** Letters spread out along a long curve, but not further apart than this many letter widths. */
   private static final float MAX_SPREAD = 1.5F;

   /** What was drawn last frame, for clicks. */
   record Hit(MapObject object, float x, float y, float x0, float y0, float x1, float y1, float[] path) {
      boolean contains(double mx, double my) {
         if (Math.hypot(mx - this.x, my - this.y) <= 8.0) {
            return true;
         }
         if (mx >= this.x0 - 2 && mx <= this.x1 + 2 && my >= this.y0 - 2 && my <= this.y1 + 2) {
            if (this.path == null) {
               return true;
            }
            for (int i = 0; i + 1 < this.path.length; i += 2) {
               if (Math.hypot(mx - this.path[i], my - this.path[i + 1]) <= 7.0) {
                  return true;
               }
            }
         }
         return false;
      }
   }

   private List<Hit> hits = List.of();

   List<Hit> hits() {
      return this.hits;
   }

   MapObject objectAt(double mx, double my) {
      for (int i = this.hits.size() - 1; i >= 0; i--) {
         if (this.hits.get(i).contains(mx, my)) {
            return this.hits.get(i).object();
         }
      }
      return null;
   }

   /**
    * @param preview the object being edited (drawn fully visible, with its label points), or null
    * @param skipId  the stored copy of the object being edited, left out
    */
   void draw(GuiGraphicsExtractor g, Font font, Projector projector, List<MapObject> objects, MapObject preview, String skipId, String selectedId, int width, int height) {
      List<MapObject> order = new ArrayList<>();
      for (MapObject object : objects) {
         if (skipId == null || !skipId.equals(object.id)) {
            order.add(object);
         }
      }
      // biggest first: they claim their label space before the villages around them
      order.sort(Comparator.comparingInt((MapObject o) -> -o.objectSize().rank()));
      if (preview != null) {
         order.add(0, preview);
      }

      List<float[]> claimed = new ArrayList<>();
      List<Hit> drawn = new ArrayList<>();
      for (MapObject object : order) {
         boolean editing = object == preview;
         float[] at = projector.project(object.x, object.y, object.z);
         if (at == null) {
            continue;
         }
         ObjectSize size = object.objectSize();
         boolean selected = object.id != null && object.id.equals(selectedId);
         // picked in the list: shown whatever the zoom, ringed
         float alpha = editing || selected ? 1.0F : size.visibility(bpp(projector, object, at));
         if (selected) {
            float r = size.dot + 4.0F;
            Shape.stroke(g, at[0] - r, at[1] - r, 2.0F * r, 2.0F * r, r, 1.5F, Ui.ACCENT);
         }
         if (alpha <= 0.02F) {
            continue;
         }
         boolean onScreen = at[0] > -200 && at[0] < width + 200 && at[1] > -200 && at[1] < height + 200;
         Hit hit;
         if (object.hasPath()) {
            hit = this.drawPathLabel(g, font, projector, object, at, alpha, editing);
         } else {
            if (!onScreen) {
               continue;
            }
            hit = this.drawPointLabel(g, font, object, at, alpha, claimed, editing);
         }
         if (hit != null) {
            drawn.add(hit);
         }
      }
      this.hits = List.copyOf(drawn);
   }

   /** Blocks per screen pixel at the object, from how far 16 blocks next to it land on screen. */
   private static double bpp(Projector projector, MapObject object, float[] at) {
      float[] ex = projector.project(object.x + 16.0, object.y, object.z);
      float[] ez = projector.project(object.x, object.y, object.z + 16.0);
      double px = 0.0;
      if (ex != null) {
         px = Math.max(px, Math.hypot(ex[0] - at[0], ex[1] - at[1]));
      }
      if (ez != null) {
         px = Math.max(px, Math.hypot(ez[0] - at[0], ez[1] - at[1]));
      }
      return px > 1.0E-4 ? 16.0 / px : Double.POSITIVE_INFINITY;
   }

   private Hit drawPointLabel(GuiGraphicsExtractor g, Font font, MapObject object, float[] at, float alpha, List<float[]> claimed, boolean editing) {
      ObjectSize size = object.objectSize();
      float scale = object.scale();
      String name = object.name == null ? "" : object.name;
      float textW = font.width(name) * scale;
      float textH = 8.0F * scale;
      float cx = at[0];
      float ty = object.hideDot ? at[1] - textH / 2.0F : at[1] - size.dot - 3.0F - textH;
      float[] rect = new float[]{cx - textW / 2.0F - 2.0F, ty - 1.0F, cx + textW / 2.0F + 2.0F, ty + textH + 1.0F};
      boolean free = editing || claimed.stream().noneMatch(r -> r[0] < rect[2] && rect[0] < r[2] && r[1] < rect[3] && rect[1] < r[3]);
      if (!object.hideDot) {
         dot(g, at[0], at[1], size, alpha);
      }
      if (free && !name.isEmpty()) {
         claimed.add(rect);
         g.pose().pushMatrix();
         g.pose().translate(cx - textW / 2.0F, ty);
         g.pose().scale(scale, scale);
         g.text(font, name, 0, 0, Ui.withAlpha(0xFFFFFFFF, alpha), true);
         g.pose().popMatrix();
      } else if (object.hideDot) {
         return null;
      }
      float r = size.dot + 1.0F;
      return new Hit(object, at[0], at[1], Math.min(rect[0], at[0] - r), Math.min(rect[1], at[1] - r), Math.max(rect[2], at[0] + r),
         Math.max(rect[3], at[1] + r), null);
   }

   private static void dot(GuiGraphicsExtractor g, float x, float y, ObjectSize size, float alpha) {
      float r = size.dot;
      Shape.fill(g, x - r - 1.0F, y - r - 1.0F, 2.0F * r + 2.0F, 2.0F * r + 2.0F, r + 1.0F, Ui.withAlpha(0xFF15151A, alpha * 0.9F));
      Shape.fill(g, x - r, y - r, 2.0F * r, 2.0F * r, r, Ui.withAlpha(size.color, alpha));
      if (size.rank() >= ObjectSize.CITY.rank()) {
         // a city gets a ring, so it reads apart from a town at a glance
         float ri = r - 2.0F;
         Shape.fill(g, x - ri, y - ri, 2.0F * ri, 2.0F * ri, ri, Ui.withAlpha(0xFF15151A, alpha));
         float rc = ri - 1.0F;
         Shape.fill(g, x - rc, y - rc, 2.0F * rc, 2.0F * rc, rc, Ui.withAlpha(size.color, alpha));
      }
   }

   private Hit drawPathLabel(GuiGraphicsExtractor g, Font font, Projector projector, MapObject object, float[] at, float alpha, boolean editing) {
      float[] path = curve(projector, object);
      if (path == null) {
         return null;
      }
      if (!object.hideDot) {
         dot(g, at[0], at[1], object.objectSize(), alpha);
      }
      if (editing) {
         guide(g, path);
      }
      String name = object.name == null ? "" : object.name;
      float scale = object.scale();
      int[] codepoints = name.codePoints().toArray();
      int n = codepoints.length;
      float[] widths = new float[n];
      float total = 0.0F;
      for (int i = 0; i < n; i++) {
         widths[i] = font.width(new String(Character.toChars(codepoints[i]))) * scale;
         total += widths[i];
      }
      float[] lengths = lengths(path);
      float length = lengths[lengths.length - 1];
      if (length < total) {
         // zoomed out until the path is shorter than the name: lay it flat at the middle instead of past the ends
         float[] mid = new float[4];
         at(path, lengths, length / 2.0F, mid);
         g.pose().pushMatrix();
         g.pose().translate(mid[0] - total / 2.0F, mid[1] - 4.0F * scale);
         g.pose().scale(scale, scale);
         g.text(font, name, 0, 0, Ui.withAlpha(0xFFFFFFFF, alpha), true);
         g.pose().popMatrix();
         float half = total / 2.0F + 2.0F;
         return new Hit(object, mid[0], mid[1], mid[0] - half, mid[1] - 5.0F * scale, mid[0] + half, mid[1] + 5.0F * scale, null);
      }
      float spread = 0.0F;
      if (n > 1 && length > total) {
         float average = total / n;
         spread = Math.min((length - total) / (n - 1), average * MAX_SPREAD);
      }
      float s = (length - (total + spread * (n - 1))) / 2.0F;
      float[] place = new float[4];
      int color = Ui.withAlpha(0xFFFFFFFF, alpha);
      float x0 = Float.MAX_VALUE;
      float y0 = Float.MAX_VALUE;
      float x1 = -Float.MAX_VALUE;
      float y1 = -Float.MAX_VALUE;
      for (int i = 0; i < n; i++) {
         float centre = s + widths[i] / 2.0F;
         at(path, lengths, centre, place);
         g.pose().pushMatrix();
         g.pose().translate(place[0], place[1]);
         g.pose().rotate((float)Math.atan2(place[3], place[2]));
         g.pose().scale(scale, scale);
         g.text(font, new String(Character.toChars(codepoints[i])), Math.round(-widths[i] / scale / 2.0F), -4, color, true);
         g.pose().popMatrix();
         s += widths[i] + spread;
      }
      for (int i = 0; i + 1 < path.length; i += 2) {
         x0 = Math.min(x0, path[i]);
         y0 = Math.min(y0, path[i + 1]);
         x1 = Math.max(x1, path[i]);
         y1 = Math.max(y1, path[i + 1]);
      }
      float pad = 6.0F * scale;
      return new Hit(object, at[0], at[1], x0 - pad, y0 - pad, x1 + pad, y1 + pad, path);
   }

   /** Screen polyline (x, y pairs) of the label curve, left to right; null when an end is behind the camera. */
   static float[] curve(Projector projector, MapObject object) {
      float[] a = projector.project(object.labelA[0], object.labelA[1], object.labelA[2]);
      float[] b = projector.project(object.labelB[0], object.labelB[1], object.labelB[2]);
      if (a == null || b == null) {
         return null;
      }
      float[] c = object.labelC == null ? null : projector.project(object.labelC[0], object.labelC[1], object.labelC[2]);
      if (c == null) {
         c = new float[]{(a[0] + b[0]) / 2.0F, (a[1] + b[1]) / 2.0F};
      }
      if (a[0] > b[0]) {
         // read left to right whichever end was placed first
         float[] t = a;
         a = b;
         b = t;
      }
      // quadratic curve that passes through C halfway along
      float px = 2.0F * c[0] - (a[0] + b[0]) / 2.0F;
      float py = 2.0F * c[1] - (a[1] + b[1]) / 2.0F;
      float[] out = new float[(SAMPLES + 1) * 2];
      for (int i = 0; i <= SAMPLES; i++) {
         float t = (float)i / SAMPLES;
         float u = 1.0F - t;
         out[i * 2] = u * u * a[0] + 2.0F * u * t * px + t * t * b[0];
         out[i * 2 + 1] = u * u * a[1] + 2.0F * u * t * py + t * t * b[1];
      }
      return out;
   }

   private static float[] lengths(float[] path) {
      int points = path.length / 2;
      float[] out = new float[points];
      for (int i = 1; i < points; i++) {
         out[i] = out[i - 1] + (float)Math.hypot(path[i * 2] - path[i * 2 - 2], path[i * 2 + 1] - path[i * 2 - 1]);
      }
      return out;
   }

   /** Point and unit direction at arc length {@code s}; past either end the curve carries on straight. */
   private static void at(float[] path, float[] lengths, float s, float[] out) {
      int last = lengths.length - 1;
      int i = 0;
      if (s >= lengths[last]) {
         i = last - 1;
      } else if (s > 0.0F) {
         while (i < last - 1 && lengths[i + 1] < s) {
            i++;
         }
      }
      float ax = path[i * 2];
      float ay = path[i * 2 + 1];
      float bx = path[i * 2 + 2];
      float by = path[i * 2 + 3];
      float seg = lengths[i + 1] - lengths[i];
      float dx = bx - ax;
      float dy = by - ay;
      float len = (float)Math.hypot(dx, dy);
      if (len < 1.0E-4F) {
         dx = 1.0F;
         dy = 0.0F;
      } else {
         dx /= len;
         dy /= len;
      }
      float along = s - lengths[i];
      if (seg < 1.0E-4F) {
         along = 0.0F;
      }
      out[0] = ax + dx * along;
      out[1] = ay + dy * along;
      out[2] = dx;
      out[3] = dy;
   }

   private static void guide(GuiGraphicsExtractor g, float[] path) {
      for (int i = 0; i + 1 < path.length; i += 4) {
         int x = Math.round(path[i]);
         int y = Math.round(path[i + 1]);
         g.fill(x - 1, y - 1, x + 1, y + 1, 0x99FFFFFF);
      }
   }

   /** The form's label points, lettered, so they can be seen while placing them. */
   static void handles(GuiGraphicsExtractor g, Font font, Projector projector, MapObject object, int activeIndex) {
      double[][] points = {object.labelA, object.labelB, object.labelC};
      String[] letters = {"A", "B", "C"};
      for (int i = 0; i < 3; i++) {
         if (points[i] == null) {
            continue;
         }
         float[] p = projector.project(points[i][0], points[i][1], points[i][2]);
         if (p == null) {
            continue;
         }
         boolean active = i == activeIndex;
         Shape.fill(g, p[0] - 6.0F, p[1] - 6.0F, 12.0F, 12.0F, 6.0F, active ? Ui.ACCENT : 0xE0202028);
         Shape.stroke(g, p[0] - 6.0F, p[1] - 6.0F, 12.0F, 12.0F, 6.0F, 1.0F, 0xFFFFFFFF);
         g.centeredText(font, letters[i], Math.round(p[0]), Math.round(p[1]) - 3, 0xFFFFFFFF);
      }
   }
}
