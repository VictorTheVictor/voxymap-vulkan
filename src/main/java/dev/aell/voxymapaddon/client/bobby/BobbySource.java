package dev.aell.voxymapaddon.client.bobby;



import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Кэш Bobby для одного мира: папка .bobby/&lt;сервер&gt;/&lt;хеш сида&gt;/&lt;ns&gt;/&lt;измерение&gt; и файлы регионов в ней.
 * При «нескольких мирах на одном сервере» Bobby держит рядом нумерованные подпапки — берём все,
 * а из повторяющихся регионов самый свежий файл.
 *
 * Классы Bobby не используются: только раскладка папок и формат Anvil. Поэтому карта одинаково
 * работает с официальным Bobby, с форком внутри Bobby Fix и вообще без запущенного Bobby
 * (например, кэш перенесён из другой сборки).
 */
public final class BobbySource {
    private static final Pattern REGION = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.mca$");

    public record RegionFile(Path path, long modified) {
    }

    private final List<Path> dirs;
    private final Map<Long, RegionFile> regions = new ConcurrentHashMap<>();
    private volatile long scannedAt;

    /** Источник — регионы самого сохранения одиночного мира, а не кэш Bobby. */
    private final boolean save;

    private BobbySource(List<Path> dirs) {
        this(dirs, false);
    }

    private BobbySource(List<Path> dirs, boolean save) {
        this.dirs = dirs;
        this.save = save;
    }

    public boolean save() {
        return save;
    }

    /**
     * Источник для 2D-карты: в одиночной игре — регионы самого сохранения (там все созданные чанки, в том числе
     * сгенерированные заранее, где игрок не бывал), иначе кэш Bobby.
     */
    public static BobbySource locateForMap(Path gameDir, WorldKey key) {
        if (System.getProperty("bobbymap.source") == null) {
            Path save = SaveRegions.regionDir(key);
            if (save != null) {
                return new BobbySource(List.of(save), true);
            }
        }
        return locate(gameDir, key);
    }

    /** The region files of a single-player save's dimension. */
    public static BobbySource ofSave(Path regionDir) {
        return new BobbySource(List.of(regionDir), true);
    }

    public static BobbySource empty() {
        return new BobbySource(List.of());
    }

    public boolean present() {
        return !dirs.isEmpty();
    }

    public List<Path> dirs() {
        return dirs;
    }

    /** Найти кэш для мира. Ничего не нашлось — пустой источник. */
    public static BobbySource locate(Path gameDir, WorldKey key) {
        String override = System.getProperty("bobbymap.source");
        if (override != null && !override.isBlank()) {
            return withLayers(Path.of(override));
        }
        Path root = gameDir.resolve(".bobby");
        if (!Files.isDirectory(root)) return empty();
        List<Path> candidates = new ArrayList<>();
        try (Stream<Path> servers = Files.list(root)) {
            for (Path server : (Iterable<Path>) servers::iterator) {
                Path dim = server.resolve(Long.toString(key.seedHash()))
                        .resolve(key.dimension().getNamespace())
                        .resolve(key.dimension().getPath());
                if (Files.isDirectory(dim)) candidates.add(dim);
            }
        } catch (IOException e) {
            dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.warn("Bobby Map: cannot list .bobby", e);
            return empty();
        }
        if (candidates.isEmpty()) return empty();
        Path best = null;
        if (candidates.size() > 1) {
            // Один и тот же сид встречается на разных адресах одного сервера (eu, eu2…) — выбираем по адресу.
            String want = WorldKey.safe(key.server()).toLowerCase(Locale.ROOT);
            String host = WorldKey.safe(key.host()).toLowerCase(Locale.ROOT);
            for (Path c : candidates) {
                String name = serverFolder(c).toLowerCase(Locale.ROOT);
                if (name.equals(want)) {
                    best = c;
                    break;
                }
                if (best == null && (name.startsWith(host + "_") || name.equals(host))) best = c;
            }
            if (best == null) best = Collections.max(candidates, (a, b) -> Long.compare(lastModified(a), lastModified(b)));
        } else {
            best = candidates.get(0);
        }
        return withLayers(best);
    }

    /**
     * Папка сервера в .bobby (в ней — хеши сидов, внутри измерения). Сначала по уже найденному кэшу этого мира, иначе —
     * по адресу сервера, как в {@link #locate}. Нет — null.
     */
    public static Path serverDir(Path gameDir, WorldKey key) {
        BobbySource located = locate(gameDir, key);
        if (located.present()) {
            return located.dirs().get(0).getParent().getParent().getParent();
        }
        Path root = gameDir.resolve(".bobby");
        if (!Files.isDirectory(root)) return null;
        String want = WorldKey.safe(key.server()).toLowerCase(Locale.ROOT);
        String host = WorldKey.safe(key.host()).toLowerCase(Locale.ROOT);
        Path best = null;
        try (Stream<Path> servers = Files.list(root)) {
            for (Path server : (Iterable<Path>) servers::iterator) {
                String name = server.getFileName().toString().toLowerCase(Locale.ROOT);
                if (name.equals(want)) return server;
                if (best == null && (name.startsWith(host + "_") || name.equals(host))) best = server;
            }
        } catch (IOException e) {
            return null;
        }
        return best;
    }

    private static String serverFolder(Path dimDir) {
        return dimDir.getParent().getParent().getParent().getFileName().toString();
    }

    private static BobbySource withLayers(Path dir) {
        List<Path> dirs = new ArrayList<>();
        dirs.add(dir);
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(Files::isDirectory)
                    .filter(p -> p.getFileName().toString().chars().allMatch(Character::isDigit))
                    .forEach(dirs::add);
        } catch (IOException ignored) {
        }
        return new BobbySource(List.copyOf(dirs));
    }

    private static long lastModified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    public static long key(int rx, int rz) {
        return ((long) rx << 32) | (rz & 0xFFFFFFFFL);
    }

    public static int keyX(long key) {
        return (int) (key >> 32);
    }

    public static int keyZ(long key) {
        return (int) key;
    }

    /** Пересмотреть папки (не чаще раза в minIntervalMs). Возвращает, изменился ли список. */
    public boolean rescan(long minIntervalMs) {
        long now = System.nanoTime() / 1_000_000L;
        if (scannedAt != 0 && now - scannedAt < minIntervalMs) return false;
        scannedAt = now;
        boolean changed = false;
        for (Path dir : dirs) {
            try (Stream<Path> s = Files.list(dir)) {
                for (Path f : (Iterable<Path>) s::iterator) {
                    Matcher m = REGION.matcher(f.getFileName().toString());
                    if (!m.matches()) continue;
                    long k = key(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
                    long mod = lastModified(f);
                    RegionFile old = regions.get(k);
                    if (old == null || mod > old.modified()) {
                        regions.put(k, new RegionFile(f, mod));
                        changed = true;
                    }
                }
            } catch (IOException e) {
                dev.aell.voxymapaddon.client.VoxyMapClient.LOGGER.debug("Bobby Map: cannot list {}", dir, e);
            }
        }
        return changed;
    }

    public RegionFile region(long key) {
        return regions.get(key);
    }

    public Map<Long, RegionFile> regions() {
        return regions;
    }
}
