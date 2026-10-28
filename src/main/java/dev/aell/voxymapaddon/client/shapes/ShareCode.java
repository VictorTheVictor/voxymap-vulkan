package dev.aell.voxymapaddon.client.shapes;

/**
 * Код фигуры — строка для обмена: {@code XWS1;тип;X;Z;ширина;высота;поворот;режим;меток;шаг;цвет;имя;символ}.
 * Формат совпадает с модом Xaero Waypoint Shapes, поэтому коды ходят в обе стороны.
 */
public final class ShareCode {
   public static final String PREFIX = "XWS1";

   private ShareCode() {
   }

   public static String encode(ShapeDraft d) {
      return encode(d.type, d.centerX, d.centerZ, d.width, d.height, d.rotation, d.densityMode, d.count, d.spacing, d.colorIndex, d.effectiveName(), d.effectiveSymbol());
   }

   public static String encode(ShapeRecord r) {
      ShapeType t = ShapeType.byId(r.shapeType);
      return encode(
         t,
         r.centerX,
         r.centerZ,
         r.width != null ? r.width : 40,
         r.height != null ? r.height : 40,
         r.rotation != null ? r.rotation : 0,
         "SPACING".equals(r.densityMode) ? ShapeParams.DensityMode.SPACING : ShapeParams.DensityMode.COUNT,
         r.count != null ? r.count : Math.max(3, r.waypointIds.size()),
         r.spacing != null ? r.spacing : 5,
         r.colorIndex != null ? r.colorIndex : 0,
         r.displayName,
         r.symbol != null ? r.symbol : t.symbol()
      );
   }

   private static String encode(ShapeType type, int cx, int cz, double w, double h, int rot, ShapeParams.DensityMode mode, int count, int spacing, int color, String name, String symbol) {
      return String.join(
         ";", PREFIX, type.id(), Integer.toString(cx), Integer.toString(cz), ShapeDraft.fmt(w), ShapeDraft.fmt(h), Integer.toString(rot), mode.name(),
         Integer.toString(count), Integer.toString(spacing), Integer.toString(color), clean(name), clean(symbol)
      );
   }

   private static String clean(String s) {
      return s == null ? "" : s.replace(';', ',').strip();
   }

   /** Разбирает код и применяет к черновику. false — это не код фигуры. */
   public static boolean apply(String code, ShapeDraft d) {
      if (code == null) {
         return false;
      }

      String s = code.strip();
      int at = s.indexOf(PREFIX);
      if (at < 0) {
         return false;
      }

      String[] f = s.substring(at).split(";", -1);
      if (f.length < 11) {
         return false;
      }

      try {
         ShapeType type = ShapeType.byId(f[1]);
         int cx = Integer.parseInt(f[2].strip());
         int cz = Integer.parseInt(f[3].strip());
         double w = Math.max(1, Double.parseDouble(f[4].strip()));
         double h = Math.max(1, Double.parseDouble(f[5].strip()));
         int rot = Integer.parseInt(f[6].strip());
         ShapeParams.DensityMode mode = "SPACING".equals(f[7].strip()) ? ShapeParams.DensityMode.SPACING : ShapeParams.DensityMode.COUNT;
         int count = Integer.parseInt(f[8].strip());
         int spacing = Integer.parseInt(f[9].strip());
         int color = Integer.parseInt(f[10].strip());
         d.type = type;
         d.centerX = cx;
         d.centerZ = cz;
         d.lockAspect = false;
         d.width = w;
         d.height = h;
         d.rotation = ((rot % 360) + 360) % 360;
         d.densityMode = mode;
         d.count = Math.max(ShapeDraft.MIN_COUNT, Math.min(ShapeDraft.MAX_COUNT, count));
         d.spacing = Math.max(ShapeDraft.MIN_SPACING, Math.min(ShapeDraft.MAX_SPACING, spacing));
         d.colorIndex = Math.max(ShapeDraft.RAINBOW, Math.min(ShapeDraft.paletteSize() - 1, color));
         if (f.length > 11 && !f[11].isBlank()) {
            d.setName(f[11].strip());
         }

         if (f.length > 12 && !f[12].isBlank()) {
            d.symbol = f[12].strip();
         }

         d.recompute();
         return true;
      } catch (NumberFormatException e) {
         return false;
      }
   }
}
