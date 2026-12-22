package dev.aell.voxymapaddon.client.bobby;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Идентификатор мира для меток и настроек. Строка {@link #getWorldId()} считается так же, как раньше
 * (SHA-256 от «хеш сида + ключ измерения», первые 32 символа), поэтому метки, сохранённые прежней
 * версией мода, остаются на месте. Хеш сида — тот же, по которому Bobby раскладывает свой кэш.
 */
public final class WorldId {

    public final ResourceKey<Level> key;
    public final long biomeSeed;
    /**
     * Which world (single-player save folder, or server) when the seed is not known: since 26.4 the client is not
     * sent it, and every world would otherwise share one id per dimension. Null: the seed alone tells worlds apart.
     */
    public final String world;

    public WorldId(ResourceKey<Level> key, long biomeSeed) {
        this(key, biomeSeed, null);
    }

    public WorldId(ResourceKey<Level> key, long biomeSeed, String world) {
        this.key = key;
        this.biomeSeed = biomeSeed;
        this.world = world;
    }

    public static WorldId of(Level level) {
        if (level == null) {
            return null;
        }
        WorldId id = new WorldId(level.dimension(), seedHash(level), worldTag());
        LegacyWorlds.claim(id);
        return id;
    }

    /** A world seen through another world's cache (Bobby): named by its own server or save. */
    public static WorldId foreign(WorldKey key) {
        return new WorldId(ResourceKey.create(Registries.DIMENSION, key.dimension()), key.seedHash(), "cache:" + key.server());
    }

    /** The world being played: its save folder in single player, the server's host otherwise. */
    private static String worldTag() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.getSingleplayerServer() != null) {
            java.nio.file.Path root = mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
            java.nio.file.Path name = root.getFileName();
            return "sp:" + (name == null ? mc.getSingleplayerServer().getWorldData().getLevelName() : name.toString());
        }
        net.minecraft.client.multiplayer.ServerData data = mc.getCurrentServer();
        if (data != null && data.ip != null) {
            String host = data.ip.trim().toLowerCase(java.util.Locale.ROOT);
            // the default port is the same server whether written or not
            if (host.endsWith(":25565")) {
                host = host.substring(0, host.length() - 6);
            }
            return "mp:" + host;
        }
        return null;
    }

    public static long seedHash(Level level) {
        // 26.4 no longer sends the hashed seed to clients; Bobby 5.2.18+ stores every world under "0".
        return 0L;
    }

    public WorldId inDimension(ResourceKey<Level> other) {
        return new WorldId(other, biomeSeed, world);
    }

    public String getWorldId() {
        if (this.world != null && this.biomeSeed == 0L) {
            return hash("w:" + this.world + "|" + key.toString());
        }
        return hash(biomeSeed + key.toString());
    }

    /** The id this dimension had before worlds were told apart (seed 0, shared by every world). */
    public String legacyWorldId() {
        return hash(0L + key.toString());
    }

    private static String hash(String data) {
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
        return o instanceof WorldId w && w.biomeSeed == biomeSeed && w.key.identifier().equals(key.identifier())
            && java.util.Objects.equals(w.world, world);
    }

    @Override
    public int hashCode() {
        return (Long.hashCode(biomeSeed) * 31 + key.identifier().hashCode()) * 31 + java.util.Objects.hashCode(world);
    }

    @Override
    public String toString() {
        return "WorldId[" + key.identifier() + ", " + biomeSeed + "]";
    }
}
