package dev.aell.voxymapaddon.client.bobby;

import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;

/**
 * Идентификатор мира для меток и настроек. Строка {@link #getWorldId()} считается так же, как раньше
 * (SHA-256 от «хеш сида + ключ измерения», первые 32 символа), поэтому метки, сохранённые прежней
 * версией мода, остаются на месте. Хеш сида — тот же, по которому Bobby раскладывает свой кэш.
 */
public final class WorldId {
    private static Field zoomSeed;

    public final ResourceKey<Level> key;
    public final long biomeSeed;

    public WorldId(ResourceKey<Level> key, long biomeSeed) {
        this.key = key;
        this.biomeSeed = biomeSeed;
    }

    public static WorldId of(Level level) {
        return level == null ? null : new WorldId(level.dimension(), seedHash(level));
    }

    public static long seedHash(Level level) {
        try {
            if (zoomSeed == null) {
                zoomSeed = BiomeManager.class.getDeclaredField("biomeZoomSeed");
                zoomSeed.setAccessible(true);
            }
            return zoomSeed.getLong(level.getBiomeManager());
        } catch (ReflectiveOperationException e) {
            return 0L;
        }
    }

    public WorldId inDimension(ResourceKey<Level> other) {
        return new WorldId(other, biomeSeed);
    }

    public String getWorldId() {
        String data = biomeSeed + key.toString();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data.getBytes(Charset.defaultCharset()));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : hash) {
                hex.append(String.format("%02x", b & 0xFF));
            }
            return hex.substring(0, 32);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof WorldId w && w.biomeSeed == biomeSeed && w.key.identifier().equals(key.identifier());
    }

    @Override
    public int hashCode() {
        return Long.hashCode(biomeSeed) * 31 + key.identifier().hashCode();
    }

    @Override
    public String toString() {
        return "WorldId[" + key.identifier() + ", " + biomeSeed + "]";
    }
}
