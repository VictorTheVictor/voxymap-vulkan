package dev.aell.voxymapaddon.client.shapes;

import dev.aell.voxymapaddon.client.map.WaypointManager;
import dev.aell.voxymapaddon.client.map.WaypointPrefs;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Черновик фигуры: тип, размеры в блоках (без предела), поворот, плотность, цвет, имя, символ, центр и уже рассчитанные
 * метки. Общая модель для панели на карте и предпросмотра.
 */
public final class ShapeDraft {
   public static final int MIN_COUNT = 3;
   public static final int MAX_COUNT = 500;
   public static final int MIN_SPACING = 1;
   public static final int MAX_SPACING = 100;
   /** Специальный «цвет»: каждая следующая метка — следующий цвет радуги. */
   public static final int RAINBOW = -1;
   private static final int[] RAINBOW_COLORS = {
      0xFFEF4444, 0xFFE39B33, 0xFFFACC15, 0xFFA3E635, 0xFF22C55E, 0xFF22D3EE, 0xFF3B82F6, 0xFF6366F1, 0xFF8B5BF7, 0xFFD946EF, 0xFFF472B6
   };

   public ShapeType type;
   public double width;
   public double height;
   public boolean lockAspect;
   public int rotation;
   public ShapeParams.DensityMode densityMode;
   public int count;
   public int spacing;
   public int colorIndex;
   public String name;
   public String symbol;
   private boolean nameTouched;
   public int centerX;
   public int centerZ;
   public ShapeSampler.Result sampled;

   public static ShapeDraft fromConfig(int centerX, int centerZ) {
      ShapesConfig cfg = ShapesConfig.get();
      ShapeDraft d = new ShapeDraft();
      d.type = ShapeType.byId(cfg.shape);
      d.width = Math.max(1, cfg.width);
      d.height = Math.max(1, cfg.height);
      d.lockAspect = cfg.lockAspect;
      d.rotation = ((cfg.rotation % 360) + 360) % 360;
      d.densityMode = "SPACING".equals(cfg.densityMode) ? ShapeParams.DensityMode.SPACING : ShapeParams.DensityMode.COUNT;
      d.count = Math.max(MIN_COUNT, Math.min(MAX_COUNT, cfg.count));
      d.spacing = Math.max(MIN_SPACING, Math.min(MAX_SPACING, cfg.spacing));
      d.colorIndex = Math.max(RAINBOW, Math.min(paletteSize() - 1, cfg.color));
      d.name = typeName(d.type);
      d.symbol = d.type.symbol();
      d.centerX = centerX;
      d.centerZ = centerZ;
      d.recompute();
      return d;
   }

   public static int paletteSize() {
      return WaypointManager.palette().length;
   }

   public static String typeName(ShapeType t) {
      return Component.translatable(t.translationKey()).getString();
   }

   /** Цвет метки номер i из n: радуга или цвет палитры. */
   public int colorFor(int i, int n) {
      if (this.colorIndex == RAINBOW) {
         return RAINBOW_COLORS[(int)((long)i * RAINBOW_COLORS.length / Math.max(1, n))];
      }

      int[] palette = WaypointManager.palette();
      return palette[Math.max(0, Math.min(palette.length - 1, this.colorIndex))];
   }

   public void selectType(ShapeType t) {
      if (!this.nameTouched || this.name.isEmpty() || this.name.equals(typeName(this.type))) {
         this.name = typeName(t);
         this.nameTouched = false;
      }

      if (this.symbol.isEmpty() || this.symbol.equals(this.type.symbol())) {
         this.symbol = t.symbol();
      }

      this.type = t;
      if (this.lockAspect) {
         this.height = Math.max(1, Math.round(this.width * this.type.defaultAspect()));
      }

      this.recompute();
   }

   public void setName(String s) {
      this.name = s;
      this.nameTouched = true;
   }

   public void setWidth(double w) {
      this.width = Math.max(1, w);
      if (this.lockAspect) {
         this.height = Math.max(1, Math.round(this.width * this.type.defaultAspect()));
      }

      this.recompute();
   }

   public void setHeight(double h) {
      this.height = Math.max(1, h);
      this.recompute();
   }

   public void setLockAspect(boolean lock) {
      this.lockAspect = lock;
      if (lock) {
         this.setWidth(this.width);
      }
   }

   /** Растянуть фигуру так, чтобы блок (bx, bz) стал её углом (с учётом поворота). */
   public void setCorner(int bx, int bz) {
      double dx = bx - this.centerX;
      double dz = bz - this.centerZ;
      double rad = Math.toRadians(this.rotation);
      double cos = Math.cos(rad);
      double sin = Math.sin(rad);
      double lx = dx * cos + dz * sin;
      double lz = -dx * sin + dz * cos;
      this.width = Math.max(1, Math.round(2 * Math.abs(lx)));
      this.height = this.lockAspect ? Math.max(1, Math.round(this.width * this.type.defaultAspect())) : Math.max(1, Math.round(2 * Math.abs(lz)));
      this.recompute();
   }

   public void setCenter(int x, int z) {
      this.centerX = x;
      this.centerZ = z;
      this.recompute();
   }

   public void centerAtPlayer() {
      Minecraft mc = Minecraft.getInstance();
      if (mc.player != null) {
         this.setCenter(mc.player.blockPosition().getX(), mc.player.blockPosition().getZ());
      }
   }

   public void setRotation(int deg) {
      this.rotation = ((deg % 360) + 360) % 360;
      this.recompute();
   }

   public void toggleDensityMode() {
      this.densityMode = this.densityMode == ShapeParams.DensityMode.COUNT ? ShapeParams.DensityMode.SPACING : ShapeParams.DensityMode.COUNT;
      this.recompute();
   }

   public int densityValue() {
      return this.densityMode == ShapeParams.DensityMode.COUNT ? this.count : this.spacing;
   }

   public void setDensityValue(int v) {
      if (this.densityMode == ShapeParams.DensityMode.COUNT) {
         this.count = Math.max(MIN_COUNT, Math.min(MAX_COUNT, v));
      } else {
         this.spacing = Math.max(MIN_SPACING, Math.min(MAX_SPACING, v));
      }

      this.recompute();
   }

   public int densityMin() {
      return this.densityMode == ShapeParams.DensityMode.COUNT ? MIN_COUNT : MIN_SPACING;
   }

   public int densityMax() {
      return this.densityMode == ShapeParams.DensityMode.COUNT ? MAX_COUNT : MAX_SPACING;
   }

   public ShapeParams params() {
      return new ShapeParams(this.type, this.centerX, this.centerZ, this.width, this.height, this.rotation, this.densityMode, this.count, this.spacing);
   }

   public void recompute() {
      this.sampled = ShapeSampler.sample(this.params());
   }

   public int pointCount() {
      return this.sampled == null ? 0 : this.sampled.points().size();
   }

   public boolean capped() {
      return this.sampled != null && this.sampled.points().size() >= ShapeSampler.MAX_POINTS;
   }

   public String effectiveName() {
      return this.name.isBlank() ? typeName(this.type) : this.name.strip();
   }

   public String effectiveSymbol() {
      return this.symbol.isBlank() ? this.type.symbol() : this.symbol.strip();
   }

   public void saveConfig() {
      ShapesConfig cfg = ShapesConfig.get();
      cfg.shape = this.type.id();
      cfg.width = (int)Math.min(Integer.MAX_VALUE, Math.round(this.width));
      cfg.height = (int)Math.min(Integer.MAX_VALUE, Math.round(this.height));
      cfg.lockAspect = this.lockAspect;
      cfg.rotation = this.rotation;
      cfg.densityMode = this.densityMode.name();
      cfg.count = this.count;
      cfg.spacing = this.spacing;
      cfg.color = this.colorIndex;
      cfg.save();
   }

   /** Ставит метки в карту мира (нашу), пишет журнал и настройки. Возвращает запись журнала или null. */
   public ShapeRecord drawInto(String worldId, int y) {
      if (this.sampled == null || this.sampled.points().size() < 2 || worldId == null) {
         return null;
      }

      List<ShapeSampler.Point> points = this.sampled.points();
      String name = this.effectiveName();
      List<WaypointManager.Spec> specs = new java.util.ArrayList<>(points.size());
      for (int i = 0; i < points.size(); i++) {
         ShapeSampler.Point p = points.get(i);
         specs.add(new WaypointManager.Spec(name + " " + (i + 1), p.x() + 0.5, y, p.z() + 0.5, this.colorFor(i, points.size())));
      }

      List<WaypointManager.Waypoint> created = WaypointManager.addAll(worldId, specs);
      Map<String, String> symbols = new HashMap<>();
      ShapeRecord record = new ShapeRecord();
      record.id = UUID.randomUUID().toString();
      record.worldId = worldId;
      record.shapeType = this.type.id();
      record.displayName = name;
      record.centerX = this.centerX;
      record.centerZ = this.centerZ;
      record.createdAt = System.currentTimeMillis();
      record.width = this.width;
      record.height = this.height;
      record.rotation = this.rotation;
      record.densityMode = this.densityMode.name();
      record.count = this.count;
      record.spacing = this.spacing;
      record.colorIndex = this.colorIndex;
      record.symbol = this.effectiveSymbol();
      for (WaypointManager.Waypoint w : created) {
         record.waypointIds.add(w.id());
         symbols.put(w.id(), record.symbol);
      }

      WaypointPrefs.setSymbols(symbols);
      ShapeStore.get().add(record);
      this.saveConfig();
      return record;
   }

   public static Double parseSize(String s) {
      try {
         double v = Double.parseDouble(s.strip().replace(',', '.'));
         return v >= 1 ? v : null;
      } catch (NumberFormatException e) {
         return null;
      }
   }

   public static Integer parseInt(String s) {
      try {
         return Integer.parseInt(s.strip());
      } catch (NumberFormatException e) {
         return null;
      }
   }

   public static String fmt(double v) {
      return Long.toString(Math.round(v));
   }
}
