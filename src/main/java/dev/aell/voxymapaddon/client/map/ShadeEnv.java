package dev.aell.voxymapaddon.client.map;

import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Параметры расчёта цвета карты: мир, высота среза или пещер, число уровней освещения, тени, глубина пещер, срез слоёв.
 * caveStart — высота, с которой рисуется пещерная карта (или {@link #NO_CAVE}); cut — срез «как в Litematica»: всё выше
 * caveStart убрано, видна сама грань среза, а то, что дальше от неё, темнее.
 */
public record ShadeEnv(
   ClientLevel level, int caveStart, int levels, boolean lighting, float singleLevelBrightness, float shadowR, float shadowG, float shadowB,
   int caveDepth, boolean cut
) {
   public static final int NO_CAVE = Integer.MAX_VALUE;
   /** Глубина пещерного среза по умолчанию, блоков. */
   public static final int CAVE_DEPTH = 30;

   public ShadeEnv(ClientLevel level, int caveStart, int levels, boolean lighting, float singleLevelBrightness, float shadowR, float shadowG, float shadowB) {
      this(level, caveStart, levels, lighting, singleLevelBrightness, shadowR, shadowG, shadowB, CAVE_DEPTH, false);
   }

   /** То же окружение со срезом на высоте y: cut — срез слоёв, иначе пещерный режим. */
   public ShadeEnv sliced(int y, int depth, boolean cut, boolean lighting) {
      return new ShadeEnv(this.level, y, this.levels, lighting, this.singleLevelBrightness, this.shadowR, this.shadowG, this.shadowB, depth, cut);
   }
}
