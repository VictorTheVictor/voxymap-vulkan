package dev.aell.voxymapaddon.client.map;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Чем измерение важно 2D-карте: границы по высоте, небо, крыша. Свои значения у каждого измерения, поэтому карта может
 * показать кэш Bobby не только текущего измерения (Незер из обычного мира, второй обычный мир сервера).
 */
public record MapDim(Identifier id, int minY, int height, int logicalHeight, boolean hasSky, boolean ceiling, float ambientLight) {
   public static MapDim of(ClientLevel level) {
      DimensionType type = level.dimensionType();
      return new MapDim(level.dimension().identifier(), level.getMinY(), level.getHeight(), type.logicalHeight(), type.hasSkyLight(), type.hasCeiling(), type.ambientLight());
   }

   /**
    * Измерение по имени: тип берётся из реестра, присланного сервером (у ванильных измерений имя типа совпадает с именем
    * мира). Нет такого типа (свои миры сервера вроде «survival») — по имени: «nether» — как Незер, «end» — как Энд, иначе
    * как обычный мир.
    */
   public static MapDim forDimension(ClientLevel level, Identifier id) {
      if (level.dimension().identifier().equals(id)) {
         return of(level);
      }

      var types = level.registryAccess().lookupOrThrow(Registries.DIMENSION_TYPE);
      var type = types.get(ResourceKey.create(Registries.DIMENSION_TYPE, id)).map(h -> h.value()).orElse(null);
      if (type == null) {
         String path = id.getPath();
         ResourceKey<DimensionType> like = path.contains("nether")
            ? ResourceKey.create(Registries.DIMENSION_TYPE, Level.NETHER.identifier())
            : path.contains("end") ? ResourceKey.create(Registries.DIMENSION_TYPE, Level.END.identifier())
            : ResourceKey.create(Registries.DIMENSION_TYPE, Level.OVERWORLD.identifier());
         type = types.get(like).map(h -> h.value()).orElse(level.dimensionType());
      }

      return new MapDim(id, type.minY(), type.height(), type.logicalHeight(), type.hasSkyLight(), type.hasCeiling(), type.ambientLight());
   }

   public int maxY() {
      return this.minY + this.height;
   }

   public boolean overworld() {
      return Level.OVERWORLD.identifier().equals(this.id);
   }

   public boolean nether() {
      return Level.NETHER.identifier().equals(this.id);
   }
}
