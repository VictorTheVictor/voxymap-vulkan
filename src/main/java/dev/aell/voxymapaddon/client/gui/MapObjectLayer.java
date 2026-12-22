package dev.aell.voxymapaddon.client.gui;

import dev.aell.voxymapaddon.client.objects.MapObject;
import dev.aell.voxymapaddon.client.objects.MapObjectType;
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
   record Hit(MapObject object, float x, float y, float x0, float y0, float x1, float y1, float[] path, List<float[]> area) {
      Hit(MapObject object, float x, float y, float x0, float y0, float x1, float y1, float[] path) {
         this(object, x, y, x0, y0, x1, y1, path, null);
      }

      boolean contains(double mx, double my) {
         if (Math.hypot(mx - this.x, my - this.y) <= 8.0) {
            return true;
         }
         if (this.area != null) {
            // an area is hit inside its outline, not anywhere in the box around it
            return inside(this.area, mx, my);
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
   private double mouseX = -1.0E9;
   private double mouseY = -1.0E9;

   /** Where the mouse is, so the line or area under it can show its outline. */
   void mouse(double x, double y) {
      this.mouseX = x;
      this.mouseY = y;
   }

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

      MapObject hovered = this.objectAt(this.mouseX, this.mouseY);
      List<float[]> claimed = new ArrayList<>();
      List<Hit> drawn = new ArrayList<>();
      for (MapObject object : order) {
         if (object.shape() != MapObjectType.Geometry.POINT) {
            Hit hit = this.drawShape(g, font, projector, object, object == preview, object.id != null && object.id.equals(selectedId),
               hovered != null && hovered.id != null && hovered.id.equals(object.id), claimed, width, height);
            if (hit != null) {
               drawn.add(hit);
            }
            continue;
         }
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

   /** Upward triangle centred on (x, y), drawn as rows. */
   private static void triangle(GuiGraphicsExtractor g, float x, float y, float r, int color) {
      int top = Math.round(y - r);
      int bottom = Math.round(y + r * 0.75F);
      for (int row = top; row < bottom; row++) {
         float t = (row + 0.5F - (y - r)) / (r * 1.75F);
         float half = t * r * 1.05F;
         g.fill(Math.round(x - half), row, Math.round(x + half), row + 1, color);
      }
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
      if (size == ObjectSize.HILL || size == ObjectSize.MOUNTAIN) {
         // a peak is a small triangle, outlined
         triangle(g, x, y, r + 2.0F, Ui.withAlpha(0xFF15151A, alpha * 0.9F));
         triangle(g, x, y, r + 0.5F, Ui.withAlpha(size.color, alpha));
         return;
      }
      Shape.fill(g, x - r - 1.0F, y - r - 1.0F, 2.0F * r + 2.0F, 2.0F * r + 2.0F, r + 1.0F, Ui.withAlpha(0xFF15151A, alpha * 0.9F));
      Shape.fill(g, x - r, y - r, 2.0F * r, 2.0F * r, r, Ui.withAlpha(size.color, alpha));
      if (size == ObjectSize.CITY) {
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
      float[] box = letters(g, font, name, object.scale(), path, Ui.withAlpha(0xFFFFFFFF, alpha));
      float pad = 6.0F * object.scale();
      if (box[4] > 0.0F) {
         return new Hit(object, box[5], box[6], box[0] - 2.0F, box[1] - 2.0F, box[2] + 2.0F, box[3] + 2.0F, null);
      }
      return new Hit(object, at[0], at[1], box[0] - pad, box[1] - pad, box[2] + pad, box[3] + pad, path);
   }

   /**
    * Letters the name along a screen path, spread out to fill it; laid flat at the middle when the path is too short.
    *
    * @return {x0, y0, x1, y1, flat ? 1 : 0, midX, midY}
    */
   private static float[] letters(GuiGraphicsExtractor g, Font font, String name, float scale, float[] path, int color) {
      return letters(g, font, name, scale, path, color, false);
   }

   /**
    * @param follow keep to the curve even where it is shorter than the name (running on past its ends), and keep the
    *               letters at their own spacing, centred, rather than spread out to fill the path
    */
   private static float[] letters(GuiGraphicsExtractor g, Font font, String name, float scale, float[] path, int color, boolean follow) {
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
      if (length < total && !follow) {
         // zoomed out until the path is shorter than the name: lay it flat at the middle instead of past the ends
         float[] mid = new float[4];
         at(path, lengths, length / 2.0F, mid);
         g.pose().pushMatrix();
         g.pose().translate(mid[0] - total / 2.0F, mid[1] - 10.0F * scale);
         g.pose().scale(scale, scale);
         g.text(font, name, 0, 0, color, true);
         g.pose().popMatrix();
         float half = total / 2.0F;
         return new float[]{mid[0] - half, mid[1] - 5.0F * scale, mid[0] + half, mid[1] + 5.0F * scale, 1.0F, mid[0], mid[1]};
      }
      float spread = 0.0F;
      if (n > 1 && length > total && !follow) {
         float average = total / n;
         spread = Math.min((length - total) / (n - 1), average * MAX_SPREAD);
      }
      float s = (length - (total + spread * (n - 1))) / 2.0F;
      float[] place = new float[4];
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
         // a river's name runs down the middle of the water; any other sits on its line, like writing on a ruled page
         g.text(font, new String(Character.toChars(codepoints[i])), Math.round(-widths[i] / scale / 2.0F), follow ? -4 : -10, color, true);
         g.pose().popMatrix();
         s += widths[i] + spread;
      }
      for (int i = 0; i + 1 < path.length; i += 2) {
         x0 = Math.min(x0, path[i]);
         y0 = Math.min(y0, path[i + 1]);
         x1 = Math.max(x1, path[i]);
         y1 = Math.max(y1, path[i + 1]);
      }
      return new float[]{x0, y0, x1, y1, 0.0F, 0.0F, 0.0F};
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
      // the name starts at A and runs toward B (upside down too, if B is to the left: round the far side of a hill)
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

   // ------------------------------------------------------------------ lines and areas

   /**
    * A river (line) or a lake, sea or region (area). The terrain already shows the water, so the shape itself is only
    * drawn when it is picked, hovered or being edited; otherwise just the name, along the river or at the area's label
    * point. Names show while the shape spans a sensible part of the screen, whatever its size.
    */
   private Hit drawShape(GuiGraphicsExtractor g, Font font, Projector projector, MapObject object, boolean editing, boolean selected,
      boolean hovered, List<float[]> claimed, int width, int height) {
      // the name sits on the ground where it is, like the outline
      float[] at = projector.project(object.x, groundY(object.x, object.z, object.y, water(object)), object.z);
      if (at == null) {
         return null;
      }
      double bpp = bpp(projector, object, at);
      double[] b = object.bounds();
      double extent = Math.hypot(b[2] - b[0], b[3] - b[1]) / bpp;
      float alpha = editing || selected ? 1.0F : extentVisibility(extent, Math.max(width, height));
      int color = object.objectSize().color;
      boolean outline = editing || selected || hovered;
      if (object.shape() == MapObjectType.Geometry.AREA) {
         List<float[]> rings = new ArrayList<>();
         for (List<double[]> ring : object.rings) {
            float[] projected = project(projector, ring, object.y, water(object));
            if (projected != null) {
               rings.add(projected);
            }
         }
         if (rings.isEmpty()) {
            return null;
         }
         if (editing || selected) {
            fillRings(g, rings, Ui.withAlpha(color, 0.22F), height);
         }
         if (outline) {
            for (float[] ring : rings) {
               polyline(g, ring, true, 1.0F, Ui.withAlpha(color, hovered && !selected && !editing ? 0.7F : 1.0F));
            }
         }
         Hit label = null;
         if (alpha > 0.02F) {
            label = object.hasPath() ? this.drawPathLabel(g, font, projector, object, at, alpha, editing)
               : this.drawPointLabel(g, font, object, at, alpha, claimed, editing);
         }
         float[] box = box(rings);
         return new Hit(object, label == null ? -1.0E9F : at[0], label == null ? -1.0E9F : at[1], box[0], box[1], box[2], box[3], null, rings);
      }

      float[] line = project(projector, object.line, object.y, water(object));
      if (line == null) {
         return null;
      }
      boolean overlay = editing || dev.aell.voxymapaddon.client.map.VoxyMapSettings.objectOverlay();
      if ((editing || selected && overlay) && object.rings != null) {
         // the river's water, as traced
         List<float[]> water = new ArrayList<>();
         for (List<double[]> ring : object.rings) {
            float[] projected = project(projector, ring, object.y, water(object));
            if (projected != null) {
               water.add(projected);
            }
         }
         fillRings(g, water, Ui.withAlpha(color, 0.25F), height);
      }
      if (outline && overlay) {
         float w = (float)Math.max(1.0, object.width / bpp);
         polyline(g, line, false, w, Ui.withAlpha(color, editing || selected ? 0.75F : 0.5F));
      }
      if (alpha > 0.02F && object.name != null && !object.name.isEmpty()) {
         if (object.hasPath()) {
            this.drawPathLabel(g, font, projector, object, at, alpha, editing);
         } else {
            this.lineLabels(g, font, object, line, alpha * riverTextAlpha(object, bpp), riverTextScale(object, bpp), width, height);
         }
      }
      float[] box = box(List.of(line));
      return new Hit(object, -1.0E9F, -1.0E9F, box[0] - 4.0F, box[1] - 4.0F, box[2] + 4.0F, box[3] + 4.0F, line, null);
   }

   /** Fades a shape's name in once it spans ~40 px and out once it is many screens across. */
   private static float extentVisibility(double px, int screen) {
      float in = (float)Math.clamp((px - 24.0) / 40.0, 0.0, 1.0);
      float out = (float)Math.clamp((screen * 24.0 - px) / (screen * 12.0), 0.0, 1.0);
      return Math.min(in, out);
   }

   /** The river's name along the river, once per stretch of screen, always following its bends. */
   /**
    * A river's name fits inside its water: letters no taller than the river is wide on screen (font glyphs are 8 units
    * tall), at most the size's own.
    */
   private static float riverTextScale(MapObject object, double bpp) {
      float across = (float)(Math.max(1.0, object.width) / bpp);
      return Math.min(object.scale(), across * 0.8F / 8.0F);
   }

   /** Too narrow on screen for its name to be read: the name fades out, and comes back as you zoom in. */
   private static float riverTextAlpha(MapObject object, double bpp) {
      return Math.clamp((riverTextScale(object, bpp) - 0.4F) / 0.15F, 0.0F, 1.0F);
   }

   private void lineLabels(GuiGraphicsExtractor g, Font font, MapObject object, float[] line, float alpha, float scale, int width, int height) {
      if (alpha <= 0.02F) {
         return;
      }
      float text = font.width(object.name) * scale;
      // a window of river a bit longer than the name: smoothing it shortens it a little on tight bends
      float window = text * 1.4F + 8.0F;
      float[] lengths = lengths(line);
      // stretch of the line that is on screen
      float first = -1.0F;
      float last = -1.0F;
      for (int i = 0; i < lengths.length; i++) {
         float x = line[i * 2];
         float y = line[i * 2 + 1];
         if (x >= 0 && x <= width && y >= 0 && y <= height) {
            if (first < 0.0F) {
               first = lengths[i];
            }
            last = lengths[i];
         }
      }
      if (first < 0.0F) {
         return;
      }
      // a quiet pale blue, so the name reads as the water's and not over the land
      int color = Ui.withAlpha(0xFFCFE6FF, alpha * 0.85F);
      float usable = Math.max(0.0F, last - first - window);
      int count = usable <= 0.0F ? 1 : Math.max(1, (int)(usable / Math.max(window * 3.0F, 260.0F)) + 1);
      float[] place = new float[4];
      for (int k = 0; k < count; k++) {
         float centre = usable <= 0.0F ? (first + last) / 2.0F
            : first + window / 2.0F + (count == 1 ? usable / 2.0F : usable * k / (count - 1));
         int samples = Math.max(12, (int)(window / 1.5F));
         float[] path = new float[(samples + 1) * 2];
         for (int i = 0; i <= samples; i++) {
            // past the river's ends the curve runs on straight, so even a short creek gets its name along it
            at(line, lengths, centre - window / 2.0F + window * i / samples, place);
            path[i * 2] = place[0];
            path[i * 2 + 1] = place[1];
         }
         smooth(path, Math.max(2, samples / 8));
         if (path[path.length - 2] < path[0]) {
            reverse(path);
         }
         letters(g, font, object.name, scale, path, color, true);
      }
   }

   private static void smooth(float[] path, int radius) {
      int n = path.length / 2;
      for (int pass = 0; pass < 2; pass++) {
         float[] copy = path.clone();
         for (int i = 0; i < n; i++) {
            float sx = 0.0F;
            float sy = 0.0F;
            int c = 0;
            for (int j = Math.max(0, i - radius); j <= Math.min(n - 1, i + radius); j++) {
               sx += copy[j * 2];
               sy += copy[j * 2 + 1];
               c++;
            }
            path[i * 2] = sx / c;
            path[i * 2 + 1] = sy / c;
         }
      }
   }

   private static void reverse(float[] path) {
      int n = path.length / 2;
      for (int i = 0; i < n / 2; i++) {
         int j = n - 1 - i;
         float x = path[i * 2];
         float y = path[i * 2 + 1];
         path[i * 2] = path[j * 2];
         path[i * 2 + 1] = path[j * 2 + 1];
         path[j * 2] = x;
         path[j * 2 + 1] = y;
      }
   }

   /**
    * Screen points of a world polyline lying on the ground (on the water for lakes and rivers), so a tilted view sees
    * the outline on the hills it goes over; null if any point is behind the camera. Heights not yet looked up use y.
    */
   static float[] project(Projector projector, List<double[]> points, double y, boolean water) {
      float[] out = new float[points.size() * 2];
      double[] heights = lineHeights(points, y, water);
      for (int i = 0; i < points.size(); i++) {
         double[] p = points.get(i);
         float[] s = projector.project(p[0], heights[i], p[1]);
         if (s == null) {
            return null;
         }
         out[i * 2] = s[0];
         out[i * 2 + 1] = s[1];
      }
      return out;
   }

   /** How far around a point the ground is looked for, and how far along the line heights are evened out (blocks). */
   private static final double GROUND_REACH = 6.0;
   private static final double SMOOTH_REACH = 24.0;

   /**
    * Heights for the points of a line or outline. A point alone could land on a roof or a treetop next to one on the
    * street: in a tilted view the line then zigzags. Each point takes the lowest ground within a few blocks (under
    * houses and trees), then the heights are evened out along the line.
    */
   static double[] lineHeights(List<double[]> points, double fallback, boolean water) {
      int n = points.size();
      double[] ground = new double[n];
      for (int i = 0; i < n; i++) {
         double[] p = points.get(i);
         ground[i] = lowGround(p[0], p[1], fallback, water);
      }
      if (n < 3) {
         return ground;
      }
      // distance along the line to each point
      double[] along = new double[n];
      for (int i = 1; i < n; i++) {
         double[] a = points.get(i - 1);
         double[] b = points.get(i);
         along[i] = along[i - 1] + Math.hypot(b[0] - a[0], b[1] - a[1]);
      }
      double[] out = new double[n];
      int from = 0;
      int to = 0;
      double sum = 0.0;
      for (int i = 0; i < n; i++) {
         while (to < n && along[to] <= along[i] + SMOOTH_REACH) {
            sum += ground[to++];
         }
         while (along[from] < along[i] - SMOOTH_REACH) {
            sum -= ground[from++];
         }
         out[i] = sum / (to - from);
      }
      return out;
   }

   /** The lowest ground within a few blocks of (x, z): the street beside a house, the floor under a tree. */
   static double lowGround(double x, double z, double fallback, boolean water) {
      double low = Double.MAX_VALUE;
      for (int k = 0; k < 5; k++) {
         double dx = k == 1 ? GROUND_REACH : k == 2 ? -GROUND_REACH : 0.0;
         double dz = k == 3 ? GROUND_REACH : k == 4 ? -GROUND_REACH : 0.0;
         int h = dev.aell.voxymapaddon.client.objects.HeightCache.height(x + dx, z + dz);
         if (h != Integer.MIN_VALUE) {
            low = Math.min(low, h);
         }
      }
      return low == Double.MAX_VALUE ? fallback : water ? Math.max(low, 63) : low;
   }

   /** Terrain height at (x, z): the water's surface over a lake or river; {@code fallback} until it is known. */
   static double groundY(double x, double z, double fallback, boolean water) {
      int h = dev.aell.voxymapaddon.client.objects.HeightCache.height(x, z);
      if (h == Integer.MIN_VALUE) {
         return fallback;
      }
      return water ? Math.max(h, 63) : h;
   }

   static boolean water(MapObject object) {
      MapObjectType kind = object.kind();
      return kind == MapObjectType.WATER || kind == MapObjectType.RIVER;
   }

   private static float[] box(List<float[]> polys) {
      float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
      for (float[] poly : polys) {
         for (int i = 0; i + 1 < poly.length; i += 2) {
            b[0] = Math.min(b[0], poly[i]);
            b[1] = Math.min(b[1], poly[i + 1]);
            b[2] = Math.max(b[2], poly[i]);
            b[3] = Math.max(b[3], poly[i + 1]);
         }
      }
      return b;
   }

   /** Even-odd point-in-polygon over all rings, so holes stay out. */
   static boolean inside(List<float[]> rings, double x, double y) {
      boolean in = false;
      for (float[] ring : rings) {
         int n = ring.length / 2;
         for (int i = 0, j = n - 1; i < n; j = i++) {
            float yi = ring[i * 2 + 1];
            float yj = ring[j * 2 + 1];
            if ((yi > y) != (yj > y)) {
               float xi = ring[i * 2];
               float xj = ring[j * 2];
               if (x < xi + (y - yi) * (xj - xi) / (yj - yi)) {
                  in = !in;
               }
            }
         }
      }
      return in;
   }

   /** Scanline even-odd fill, one GUI pixel row at a time. */
   private static void fillRings(GuiGraphicsExtractor g, List<float[]> rings, int color, int height) {
      float[] box = box(rings);
      int top = Math.max(0, (int)Math.floor(box[1]));
      int bottom = Math.min(height, (int)Math.ceil(box[3]));
      float[] xs = new float[64];
      for (int row = top; row < bottom; row++) {
         float y = row + 0.5F;
         int count = 0;
         for (float[] ring : rings) {
            int n = ring.length / 2;
            for (int i = 0, j = n - 1; i < n; j = i++) {
               float yi = ring[i * 2 + 1];
               float yj = ring[j * 2 + 1];
               if ((yi > y) != (yj > y)) {
                  if (count == xs.length) {
                     xs = java.util.Arrays.copyOf(xs, count * 2);
                  }
                  xs[count++] = ring[i * 2] + (y - yi) * (ring[j * 2] - ring[i * 2]) / (yj - yi);
               }
            }
         }
         java.util.Arrays.sort(xs, 0, count);
         for (int i = 0; i + 1 < count; i += 2) {
            int x0 = Math.round(xs[i]);
            int x1 = Math.round(xs[i + 1]);
            if (x1 > x0) {
               g.fill(x0, row, x1, row + 1, color);
            }
         }
      }
   }

   /** Stroke of a screen polyline as rotated quads. */
   static void polyline(GuiGraphicsExtractor g, float[] points, boolean closed, float w, int color) {
      int n = points.length / 2;
      int segments = closed ? n : n - 1;
      for (int i = 0; i < segments; i++) {
         int j = (i + 1) % n;
         float ax = points[i * 2];
         float ay = points[i * 2 + 1];
         float dx = points[j * 2] - ax;
         float dy = points[j * 2 + 1] - ay;
         float len = (float)Math.hypot(dx, dy);
         if (len < 0.01F) {
            continue;
         }
         g.pose().pushMatrix();
         g.pose().translate(ax, ay);
         g.pose().rotate((float)Math.atan2(dy, dx));
         g.pose().translate(0.0F, -w / 2.0F);
         g.pose().scale(len + (closed || w > 1.5F ? w * 0.5F : 0.0F), w);
         g.fill(0, 0, 1, 1, color);
         g.pose().popMatrix();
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
