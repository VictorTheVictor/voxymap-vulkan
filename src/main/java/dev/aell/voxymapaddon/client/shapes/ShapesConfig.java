package dev.aell.voxymapaddon.client.shapes;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/** Последние настройки панели фигур (config/voxymap-shapes.properties). */
public final class ShapesConfig {
   private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("voxymapaddon-shapes.properties");
   private static final ShapesConfig INSTANCE = new ShapesConfig();

   public String shape = "heart_classic";
   public int width = 40;
   public int height = 40;
   public boolean lockAspect = true;
   public int rotation = 0;
   public String densityMode = "COUNT";
   public int count = 60;
   public int spacing = 5;
   /** -1 — радуга, иначе индекс палитры меток. */
   public int color = 0;
   public boolean highlight = false;
   private boolean loaded;

   private ShapesConfig() {
   }

   public static ShapesConfig get() {
      if (!INSTANCE.loaded) {
         INSTANCE.load();
      }

      return INSTANCE;
   }

   private void load() {
      this.loaded = true;
      if (!Files.isRegularFile(FILE)) {
         return;
      }

      Properties p = new Properties();
      try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
         p.load(reader);
         this.shape = p.getProperty("shape", this.shape);
         this.width = Integer.parseInt(p.getProperty("width", Integer.toString(this.width)));
         this.height = Integer.parseInt(p.getProperty("height", Integer.toString(this.height)));
         this.lockAspect = Boolean.parseBoolean(p.getProperty("lockAspect", Boolean.toString(this.lockAspect)));
         this.rotation = Integer.parseInt(p.getProperty("rotation", Integer.toString(this.rotation)));
         this.densityMode = p.getProperty("densityMode", this.densityMode);
         this.count = Integer.parseInt(p.getProperty("count", Integer.toString(this.count)));
         this.spacing = Integer.parseInt(p.getProperty("spacing", Integer.toString(this.spacing)));
         this.color = Integer.parseInt(p.getProperty("color", Integer.toString(this.color)));
         this.highlight = Boolean.parseBoolean(p.getProperty("highlight", "false"));
      } catch (IOException | NumberFormatException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not read shapes settings", e);
      }
   }

   public void save() {
      Properties p = new Properties();
      p.setProperty("shape", this.shape);
      p.setProperty("width", Integer.toString(this.width));
      p.setProperty("height", Integer.toString(this.height));
      p.setProperty("lockAspect", Boolean.toString(this.lockAspect));
      p.setProperty("rotation", Integer.toString(this.rotation));
      p.setProperty("densityMode", this.densityMode);
      p.setProperty("count", Integer.toString(this.count));
      p.setProperty("spacing", Integer.toString(this.spacing));
      p.setProperty("color", Integer.toString(this.color));
      p.setProperty("highlight", Boolean.toString(this.highlight));
      try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
         p.store(writer, "VoxyMap waypoint shapes");
      } catch (IOException e) {
         VoxyMapClient.LOGGER.warn("[VoxyMap] Could not save shapes settings", e);
      }
   }
}
