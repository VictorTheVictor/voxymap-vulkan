package dev.aell.voxymapaddon.client;

import dev.aell.voxymapaddon.client.gui.MapScreen;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** Самотест (только с -Dvoxymap.selfTest): мир, карта по кэшу Bobby (-Dbobbymap.source), снимки run/screenshots, итог run/voxymap-selftest.txt. */
final class SelfTest {
   private static final List<String> report = new ArrayList<>();
   private static int ticks;
   private static int stage;
   private static final int[] SHOT_AT = {300, 400, 500};
   private static int shot;

   private SelfTest() {
   }

   static void install() {
      ClientTickEvents.END_CLIENT_TICK.register(SelfTest::tick);
   }

   private static void log(String s) {
      VoxyMapClient.LOGGER.info("[VMTEST] {}", s);
      report.add(s);
   }

   private static void set(Object o, String name, double v) throws ReflectiveOperationException {
      Field f = o.getClass().getDeclaredField(name);
      f.setAccessible(true);
      f.setDouble(o, v);
   }

   private static dev.aell.voxymapaddon.client.ui.VmSettingsScreen uiScreen;
   private static int uiShot;

   /** Снимки нового экрана настроек: каждая вкладка, поиск, наведение на строки. */
   private static void uiTest(Minecraft mc) {
      if ("perf".equals(System.getProperty("voxymap.uiTest"))) {
         perfTest(mc);
         return;
      }

      if ("model".equals(System.getProperty("voxymap.uiTest"))) {
         modelTest(mc);
         return;
      }

      if ("2d".equals(System.getProperty("voxymap.uiTest"))) {
         map2dTest(mc);
         return;
      }

      if ("shapes".equals(System.getProperty("voxymap.uiTest"))) {
         shapesTest(mc);
         return;
      }

      boolean onMap = "map".equals(System.getProperty("voxymap.uiTest"));
      if (ticks == 2) {
         if (onMap) {
            MapScreen map = new MapScreen();
            mc.setScreenAndShow(map);
         } else {
            uiScreen = new dev.aell.voxymapaddon.client.ui.VmSettingsScreen(null);
            mc.setScreenAndShow(uiScreen);
         }
      }

      if (onMap && ticks == 12 && mc.gui.screen() instanceof MapScreen map) {
         try {
            Field f = MapScreen.class.getDeclaredField("settingsOpen");
            f.setAccessible(true);
            f.setBoolean(map, true);
         } catch (ReflectiveOperationException e) {
            log("reflect FAIL " + e);
         }
      }

      int[] at = {40, 90, 140, 190, 240, 290};
      if (uiShot < at.length && ticks >= at[uiShot]) {
         String name = "ui" + uiShot;
         if (onMap) {
            double w = mc.getWindow().getGuiScaledWidth();
            double h = mc.getWindow().getGuiScaledHeight();
            double cell = (Math.min(380, w - 24) - 24) / 9.0;
            double left = w - Math.min(380, w - 24) - 12 + 12;
            if (uiShot >= 1 && uiShot <= 4) {
               int[] tabs = {0, 3, 5, 8};
               clickAbs(mc, left + (tabs[uiShot - 1] + 0.5) * cell, 82);
            }
         } else if (uiShot == 1) {
            click(mc, 0.17, 0.30);
         } else if (uiShot == 2) {
            click(mc, 0.17, 0.46);
         } else if (uiShot == 3) {
            click(mc, 0.17, 0.62);
         } else if (uiShot == 4) {
            click(mc, 0.17, 0.78);
         }

         Screenshot.grab(mc.gameDirectory, name + ".png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
         log("ui shot " + name);
         uiShot++;
      }

      if (uiShot >= at.length && ticks > at[at.length - 1] + 30) {
         log("DONE");
         try {
            Files.write(Path.of(mc.gameDirectory.getPath(), "voxymap-selftest.txt"), report);
         } catch (IOException ignored) {
         }

         stage = 6;
         mc.stop();
      }
   }

   private static jdk.jfr.Recording perfRec;
   private static long perfFps;
   private static int perfFrames;
   private static double perfX;
   private static int perfProbeX;
   private static int perfProbeZ;
   private static int perfProbeBefore;
   private static double perfZ;
   private static double perfYaw;

   /**
    * Цена миникарты в кадре: 30 с стоя и 30 с в полёте (новые чанки), на каждую фазу запись JFR основного потока
    * (выборки раз в 2 мс) в run/perf-&lt;фаза&gt;.jfr и средний FPS; в начале снимок vm_perf.png для сравнения картинки.
    */
   private static void perfTest(Minecraft mc) {
      if (ticks == 2) {
         mc.player.connection.sendCommand("time set 6000");
         mc.player.getAbilities().flying = true;
      }

      // пометки «чанк изменился»: золотая площадка в соседнем чанке появляется на миникарте без обхода по таймеру
      if (ticks == 100) {
         perfProbeX = mc.player.getBlockX() + 20;
         perfProbeZ = mc.player.getBlockZ() + 3;
         perfProbeBefore = dev.aell.voxymapaddon.client.map.MinimapRenderer.mosaicAt(perfProbeX, perfProbeZ);
         mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d minecraft:gold_block",
            perfProbeX - 1, mc.player.getBlockY() + 12, perfProbeZ - 1, perfProbeX + 1, mc.player.getBlockY() + 12, perfProbeZ + 1));
      }

      if (ticks == 140) {
         int after = dev.aell.voxymapaddon.client.map.MinimapRenderer.mosaicAt(perfProbeX, perfProbeZ);
         int r = after >> 16 & 0xFF;
         int gr = after >> 8 & 0xFF;
         int b = after & 0xFF;
         boolean gold = after != perfProbeBefore && r > 150 && gr > 120 && b < gr - 40;
         log(String.format("contract minimap-dirty %s before=%08X after=%08X", gold ? "OK" : "FAIL", perfProbeBefore, after));
      }

      if (ticks == 200) {
         Screenshot.grab(mc.gameDirectory, "vm_perf.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
         log("perf shot at " + mc.player.blockPosition());
      }

      if (ticks == 220 || ticks == 820) {
         perfRec = new jdk.jfr.Recording();
         perfRec.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(2));
         perfRec.enable("jdk.NativeMethodSample").withPeriod(java.time.Duration.ofMillis(2));
         perfRec.start();
         perfFps = 0;
         perfFrames = 0;
      }

      if (perfRec != null) {
         perfFps += mc.getFps();
         perfFrames++;
      }

      if (ticks == 820) {
         perfX = mc.player.getX();
         perfZ = mc.player.getZ();
         perfYaw = 0.0;
      }

      if (ticks > 820 && ticks < 1420) {
         // полёт по дуге ~12 блоков/с на высоте 140 (телепорт с сервера — локальный сдвиг игрока откатывается): чанки грузятся, миникарта едет
         perfYaw += 0.3;
         double r = Math.toRadians(perfYaw);
         perfX -= Math.sin(r) * 0.6;
         perfZ += Math.cos(r) * 0.6;
         mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "tp @s %.2f 140 %.2f %.1f 30", perfX, perfZ, perfYaw));
      }

      if (ticks == 810 || ticks == 1420) {
         String phase = ticks == 810 ? "still" : "fly";
         perfRec.stop();
         try {
            perfRec.dump(Path.of(mc.gameDirectory.getPath(), "perf-" + phase + ".jfr"));
         } catch (IOException e) {
            log("jfr dump FAIL " + e);
         }

         perfRec.close();
         perfRec = null;
         log("perf " + phase + " fps=" + (perfFrames == 0 ? 0 : perfFps / perfFrames) + " at " + mc.player.blockPosition());
      }

      if (ticks == 1450) {
         log("DONE");
         try {
            Files.write(Path.of(mc.gameDirectory.getPath(), "voxymap-selftest.txt"), report);
         } catch (IOException ignored) {
         }

         stage = 6;
         mc.stop();
      }
   }

   /** Фигуры из меток: панель, предпросмотр, рисование сердца, учёт меток и удаление. */
   private static void shapesTest(Minecraft mc) {
      try {
         if (ticks == 2) {
            map2dScreen = new MapScreen();
            mc.setScreenAndShow(map2dScreen);
         }

         if (ticks == 10 && map2dScreen != null) {
            set(map2dScreen, "viewCenterX", -4417.0);
            set(map2dScreen, "viewCenterZ", -7385.0);
            set(map2dScreen, "blocksPerPixel", 0.5);
            map2dScreen.set2D(true);
            map2dScreen.toggleShapes();
         }

         if (map2dScreen == null || ticks < 12) {
            return;
         }

         Field f = MapScreen.class.getDeclaredField("shapes");
         f.setAccessible(true);
         var panel = (dev.aell.voxymapaddon.client.ui.ShapesPanel)f.get(map2dScreen);
         if (ticks == 60 && panel.draft() != null) {
            panel.draft().setWidth(70);
            panel.draft().setCenter(-4417, -7385);
         }

         if (ticks == 100) {
            Screenshot.grab(mc.gameDirectory, "sh0.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
            log("shape shot sh0");
         }

         if (ticks == 120) {
            String world = dev.aell.voxymapaddon.client.bobby.WorldId.of(mc.level).getWorldId();
            int before = dev.aell.voxymapaddon.client.map.WaypointManager.forWorld(world).size();
            var record = panel.draft().drawInto(world, 70);
            int after = dev.aell.voxymapaddon.client.map.WaypointManager.forWorld(world).size();
            log("shape drawn " + (record == null ? "NULL" : record.waypointIds.size()) + " waypoints " + before + " -> " + after);
         }

         if (ticks == 170) {
            Screenshot.grab(mc.gameDirectory, "sh1.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
            log("shape shot sh1");
         }

         if (ticks == 200) {
            String world = dev.aell.voxymapaddon.client.bobby.WorldId.of(mc.level).getWorldId();
            int removed = dev.aell.voxymapaddon.client.shapes.ShapeStore.get().removeAll(world);
            log("shape removed " + removed + " waypoints left " + dev.aell.voxymapaddon.client.map.WaypointManager.forWorld(world).size());
         }

         if (ticks > 230) {
            log("DONE");
            Files.write(Path.of(mc.gameDirectory.getPath(), "voxymap-selftest.txt"), report);
            stage = 6;
            mc.stop();
         }
      } catch (ReflectiveOperationException | IOException e) {
         log("shapes test FAIL " + e);
      }
   }

   private static MapScreen map2dScreen;

   private static int m2dPhase;
   private static int m2dPhaseTick;
   private static long m2dOpenedAt;
   private static final String[] M2D_ALL = {
      "surface", "layers40", "layers12", "scrub", "zoomout", "reopen", "keep-layers", "reset-speed", "player", "player-walk", "3d-layers", "3d-surface",
      "3d-flicker", "3d-focus", "focus-gap", "focus-spot", "focus-layers", "ui-lts", "ui-vanilla", "ui-column", "dims", "ui-new", "select", "f1", "compass", "cap-fp", "3d-layers-far", "caves-far", "cave-mode", "map-grid", "map-marks"
   };
   /** -Dvoxymap.phases=a,b — только эти шаги (по порядку из M2D_ALL). */
   private static final String[] M2D_PHASES = phases();

   private static String[] phases() {
      String only = System.getProperty("voxymap.phases", "");
      if (only.isBlank()) {
         return M2D_ALL;
      }

      java.util.Set<String> want = new java.util.HashSet<>(java.util.Arrays.asList(only.split(",")));
      return java.util.Arrays.stream(M2D_ALL).filter(want::contains).toArray(String[]::new);
   }

   private static Object m2dDims;
   /** Метки стенда, спрятанные на время витринных снимков разметки: id → прежний показ. */
   private static final java.util.Map<String, dev.aell.voxymapaddon.client.map.WaypointDisplay> m2dHiddenMarks = new java.util.HashMap<>();
   private static int m2dDimRow(String dim, boolean other) {
      var list = dev.aell.voxymapaddon.client.map.MapWorlds.list();
      for (int i = 0; i < list.size(); i++) {
         var e = list.get(i);
         if (e.key().dimension().toString().equals(dim) && e.detail().isEmpty() != other) {
            return i;
         }
      }

      return -1;
   }

   /** Щелчок по кнопке измерения (открывает список). */
   private static void m2dOpenDims(Minecraft mc) throws ReflectiveOperationException {
      Object bar = field(map2dScreen, "dimensionBar");
      clickAbs(mc, intField(bar, "bx") + 30, intField(bar, "by") + 11);
   }

   /** Щелчок по строке i открытого списка (строки появляются после кадра отрисовки). */
   private static void m2dClickDimRow(Minecraft mc, int i) throws ReflectiveOperationException {
      Object bar = field(map2dScreen, "dimensionBar");
      clickAbs(mc, intField(bar, "bx") + 40, intField(bar, "ly") + 3 + i * 18 + 9);
   }

   private static double doubleField(Object o, String name) throws ReflectiveOperationException {
      Field f = o.getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.getDouble(o);
   }

   private static int intField(Object o, String name) throws ReflectiveOperationException {
      Field f = o.getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.getInt(o);
   }

   private static void m2dShot(Minecraft mc, String name) {
      Screenshot.grab(mc.gameDirectory, name + ".png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
      var engine = dev.aell.voxymapaddon.client.map.Map2dEngine.get();
      log("2d shot " + name + " drawn=" + (engine == null ? -1 : engine.tiles().drawnTiles()) + " " + (engine == null ? "" : engine.stats()));
   }

   /**
    * 2D-карта нового движка (кэш Bobby → свой кэш плиток): открытие по умолчанию в 2D, время до полной картинки,
    * срез слоёв на двух высотах, сильное отдаление (обзорные уровни), повторное открытие (из памяти/диска),
    * живая модель игрока, 3D со срезом слоёв. Снимки run/screenshots/m2d-*.png.
    */
   private static void map2dTest(Minecraft mc) {
      try {
         String center = System.getProperty("voxymap.center", "-4417,-7385");
         String[] c = center.split(",");
         double cx = Double.parseDouble(c[0]);
         double cz = Double.parseDouble(c[1]);
         if (ticks == 2) {
            mc.player.connection.sendCommand("time set 6000");
            map2dScreen = new MapScreen();
            mc.setScreenAndShow(map2dScreen);
            m2dOpenedAt = System.nanoTime();
            m2dPhase = 0;
            m2dPhaseTick = 0;
         }

         if (map2dScreen == null || ticks < 4) {
            return;
         }

         if (ticks == 4) {
            log("opened mode2D=" + map2dScreen.is2D());
            set(map2dScreen, "viewCenterX", cx);
            set(map2dScreen, "viewCenterZ", cz);
            set(map2dScreen, "blocksPerPixel", 2.0);
         }

         var engine = dev.aell.voxymapaddon.client.map.Map2dEngine.get();
         if (ticks % 20 == 0 && engine != null) {
            log(String.format(java.util.Locale.ROOT, "t=%d phase=%s drawn=%d %s fps=%d", ticks, M2D_PHASES[Math.min(m2dPhase, M2D_PHASES.length - 1)],
               engine.tiles().drawnTiles(), engine.stats(), mc.getFps()));
         }

         m2dPhaseTick++;
         String phase = m2dPhase < M2D_PHASES.length ? M2D_PHASES[m2dPhase] : "done";
         switch (phase) {
            case "surface" -> {
               if (m2dPhaseTick == 1) {
                  perfRec = new jdk.jfr.Recording();
                  perfRec.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(5));
                  perfRec.start();
               }

               if (m2dPhaseTick == 500 && perfRec != null) {
                  perfRec.stop();
                  perfRec.dump(Path.of(mc.gameDirectory.getPath(), "perf-2d.jfr"));
                  perfRec.close();
                  perfRec = null;
               }

               if (m2dPhaseTick == 60) {
                  m2dShot(mc, "m2d-surface-3s");
               }

               if (m2dPhaseTick == 600) {
                  m2dShot(mc, "m2d-surface");
                  log(String.format(java.util.Locale.ROOT, "surface ready after %.1fs", (System.nanoTime() - m2dOpenedAt) / 1.0E9));
                  nextPhase();
               }
            }
            case "layers40" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(true);
                  setInt(map2dScreen, "sliceY", 40);
                  m2dOpenedAt = System.nanoTime();
                  perfRec = new jdk.jfr.Recording();
                  perfRec.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(5));
                  perfRec.start();
               }

               m2dReport(engine, "layers40");
               if (m2dPhaseTick == 199 && perfRec != null) {
                  perfRec.stop();
                  perfRec.dump(Path.of(mc.gameDirectory.getPath(), "perf-layers.jfr"));
                  perfRec.close();
                  perfRec = null;
               }

               if (m2dPhaseTick == 200) {
                  m2dShot(mc, "m2d-layers40");
                  nextPhase();
               }
            }
            case "layers12" -> {
               if (m2dPhaseTick == 1) {
                  setInt(map2dScreen, "sliceY", 12);
                  m2dOpenedAt = System.nanoTime();
               }

               m2dReport(engine, "layers12");

               if (m2dPhaseTick == 40) {
                  m2dShot(mc, "m2d-layers12-2s");
               }

               if (m2dPhaseTick == 200) {
                  m2dShot(mc, "m2d-layers12");
                  nextPhase();
               }
            }
            case "scrub" -> {
               // листание слоёв: по слою каждые 3 тика, 20 слоёв, потом время до полной картинки последнего
               if (m2dPhaseTick <= 60 && m2dPhaseTick % 3 == 1) {
                  setInt(map2dScreen, "sliceY", 30 + m2dPhaseTick / 3);
                  m2dOpenedAt = System.nanoTime();
                  m2dReported = false;
               }

               if (m2dPhaseTick > 60) {
                  m2dReport(engine, "scrub-last");
               }

               if (m2dPhaseTick == 260) {
                  m2dShot(mc, "m2d-scrub");
                  nextPhase();
               }
            }
            case "zoomout" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(false);
                  set(map2dScreen, "blocksPerPixel", 24.0);
               }

               if (m2dPhaseTick == 400) {
                  m2dShot(mc, "m2d-zoomout");
                  nextPhase();
               }
            }
            case "reopen" -> {
               if (m2dPhaseTick == 1) {
                  mc.setScreenAndShow(null);
               }

               if (m2dPhaseTick == 20) {
                  map2dScreen = new MapScreen();
                  mc.setScreenAndShow(map2dScreen);
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 2.0);
                  m2dOpenedAt = System.nanoTime();
               }

               if (m2dPhaseTick == 22) {
                  m2dShot(mc, "m2d-reopen-2ticks");
               }

               if (m2dPhaseTick == 60) {
                  nextPhase();
               }
            }
            case "keep-layers" -> {
               // режим слоёв и высота среза переживают закрытие карты; миникарта видит тот же режим
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(true);
                  setInt(map2dScreen, "sliceY", 37);
               }

               if (m2dPhaseTick == 10) {
                  mc.setScreenAndShow(null);
               }

               if (m2dPhaseTick == 20) {
                  map2dScreen = new MapScreen();
                  mc.setScreenAndShow(map2dScreen);
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
               }

               if (m2dPhaseTick == 30) {
                  boolean ok = map2dScreen.layers() && map2dScreen.slice() == 37 && !map2dScreen.sliceAuto()
                     && dev.aell.voxymapaddon.client.map.MapViewState.layers && dev.aell.voxymapaddon.client.map.MapViewState.sliceY == 37;
                  log("contract keep-layers " + (ok ? "OK" : "FAIL") + " layers=" + map2dScreen.layers() + " slice=" + map2dScreen.slice());
                  map2dScreen.setLayers(false);
                  nextPhase();
               }
            }
            case "reset-speed" -> {
               // золотая стрелка сброса: скорость камеры с края (0.25×) возвращается к 1×
               if (m2dPhaseTick == 1) {
                  double before = dev.aell.voxymapaddon.client.map.VoxyMapSettings.cameraSpeedMultiplier();
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.changeCameraSpeed(0.25 - before);
                  for (dev.aell.voxymapaddon.client.ui.SettingsModel.Group group : dev.aell.voxymapaddon.client.ui.SettingsModel.build(map2dScreen)) {
                     for (dev.aell.voxymapaddon.client.ui.SettingsModel.Setting s : group.items()) {
                        if (s.entry == dev.aell.voxymapaddon.client.gui.SettingsCatalog.Entry.SPEED) {
                           dev.aell.voxymapaddon.client.ui.SettingsModel.resetOne(s);
                        }
                     }
                  }

                  double after = dev.aell.voxymapaddon.client.map.VoxyMapSettings.cameraSpeedMultiplier();
                  log(String.format(java.util.Locale.ROOT, "contract reset-speed %s after=%.2f", Math.abs(after - 1.0) < 1.0E-6 ? "OK" : "FAIL", after));
                  dev.aell.voxymapaddon.client.map.MobMarkerCache.tick(mc);
                  boolean radarUnlocked = true;
                  for (dev.aell.voxymapaddon.client.ui.SettingsModel.Group group : dev.aell.voxymapaddon.client.ui.SettingsModel.build(map2dScreen)) {
                     if (group.id() == dev.aell.voxymapaddon.client.gui.SettingsCatalog.Group.RADAR) {
                        for (dev.aell.voxymapaddon.client.ui.SettingsModel.Setting s : group.items()) {
                           radarUnlocked &= s.enabled.getAsBoolean();
                        }
                     }
                  }
                  log("contract map-entities " + (radarUnlocked ? "OK" : "FAIL") + " snapshot=" + dev.aell.voxymapaddon.client.map.MobMarkerCache.snapshot().size());
                  nextPhase();
               }
            }
            case "player" -> {
               if (m2dPhaseTick == 1) {
                  mc.player.getAbilities().flying = false;
                  map2dScreen.set2D(true);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 0.25);
               }

               if (m2dPhaseTick == 160) {
                  m2dShot(mc, "m2d-player");
                  nextPhase();
               }
            }
            case "player-walk" -> {
               // идёт на восток: модель должна смотреть вправо и шагать
               mc.player.setYRot(-90.0F);
               mc.player.setYBodyRot(-90.0F);
               mc.player.setYHeadRot(-90.0F);
               mc.player.setDeltaMovement(0.21, mc.player.getDeltaMovement().y, 0.0);
               if (m2dPhaseTick == 30) {
                  m2dShot(mc, "m2d-player-east");
                  nextPhase();
               }
            }
            case "3d-layers" -> {
               if (m2dPhaseTick == 80) {
                  sampleRenderThread(mc);
               }

               if (m2dPhaseTick == 60) {
                  perfRec = new jdk.jfr.Recording();
                  perfRec.enable("jdk.ExecutionSample").withPeriod(java.time.Duration.ofMillis(2));
                  perfRec.start();
               }

               if (m2dPhaseTick == 230 && perfRec != null) {
                  perfRec.stop();
                  perfRec.dump(Path.of(mc.gameDirectory.getPath(), "perf-3dlayers.jfr"));
                  perfRec.close();
                  perfRec = null;
               }

               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 0.125);
                  map2dScreen.setLayers(true);
                  setInt(map2dScreen, "sliceY", mc.player.getBlockY() - 6);
               }

               if (m2dPhaseTick == 240) {
                  m2dShot(mc, "m2d-3d-layers");
                  nextPhase();
               }
            }
            case "3d-layers-far" -> {
               // как у игрока: 3D издалека, срез глубоко под землёй — за пределами живых чанков нужна крышка среза
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 3.0);
                  map2dScreen.setLayers(true);
                  setInt(map2dScreen, "sliceY", -31);
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-3d-layers-far");
                  nextPhase();
               }
            }
            case "caves-far" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 3.0);
                  map2dScreen.setLayers(true);
                  setInt(map2dScreen, "sliceY", -31);
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-layers-far");
                  nextPhase();
               }
            }
            case "cave-mode" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  map2dScreen.setLayers(false);
                  map2dScreen.setCave(true);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 2.0);
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-cave-mode");
                  map2dScreen.setCave(false);
                  nextPhase();
               }
            }
            case "3d-surface" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(false);
               }

               if (m2dPhaseTick == 120) {
                  m2dShot(mc, "m2d-3d-surface");
                  nextPhase();
               }
            }
            case "3d-focus" -> {
               // фокус на игроке: крыша из камня над игроком, снимки 3D-карты без фокуса и с ним
               if (m2dPhaseTick == 1) {
                  // крыша из красной шерсти над игроком (наглядно: что убирает фокус)
                  mc.player.connection.sendCommand("fill ~-7 ~4 ~-7 ~7 ~4 ~7 minecraft:red_wool");
                  map2dScreen.setLayers(false);
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 0.25);
                  if (dev.aell.voxymapaddon.client.map.VoxyMapSettings.playerFocus()) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.togglePlayerFocus();
                  }
               }

               if (m2dPhaseTick == 260) {
                  m2dShot(mc, "m2d-focus-off");
                  dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(null, null);
                  System.setProperty("voxymap.focusAt", mc.player.getX() + "," + (mc.player.getY() - 30.0) + "," + mc.player.getZ());
               }

               if (m2dPhaseTick == 300) {
                  // край — размытие (по умолчанию)
                  m2dShot(mc, "m2d-focus-on");
                  log("contract focus-active " + (dev.aell.voxymapaddon.client.map.PlayerFocus.active() ? "OK" : "FAIL")
                     + " composites=" + dev.aell.voxymapaddon.client.map.FocusCompositor.composites());
                  log("contract focus-composite " + (dev.aell.voxymapaddon.client.map.FocusCompositor.composites() > 0 ? "OK" : "FAIL"));
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setFocusSize(50.0, false);
               }

               if (m2dPhaseTick == 330) {
                  // самый маленький круг
                  m2dShot(mc, "m2d-focus-min");
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setFocusSize(500.0, false);
                  log("contract focus-max " + (dev.aell.voxymapaddon.client.map.VoxyMapSettings.focusSize() == dev.aell.voxymapaddon.client.map.VoxyMapSettings.FOCUS_SIZE_MAX ? "OK" : "FAIL"));
               }

               if (m2dPhaseTick == 360) {
                  // размер меняется на лету
                  m2dShot(mc, "m2d-focus-big");
                  // вплотную к цели (в фокусе можно глубже обычного предела)
                  System.clearProperty("voxymap.focusAt");
                  set(map2dScreen, "blocksPerPixel", 0.01);
               }

               if (m2dPhaseTick == 420) {
                  m2dShot(mc, "m2d-focus-close");
                  log(String.format(java.util.Locale.ROOT, "contract focus-close %s bpp=%.4f fov=%.2f",
                     doubleField(map2dScreen, "blocksPerPixel") <= 0.0101 ? "OK" : "FAIL", doubleField(map2dScreen, "blocksPerPixel"),
                     dev.aell.voxymapaddon.client.map.VoxyMapCameraController.fov()));
                  // отдаление: вырез не шире 20 блоков мира — сквозь него не видно неба
                  set(map2dScreen, "blocksPerPixel", 3.0);
               }

               if (m2dPhaseTick == 470) {
                  m2dShot(mc, "m2d-focus-far");
                  log("contract focus-far-capped " + (dev.aell.voxymapaddon.client.map.FocusCompositor.wellRadius() <= 20.01F ? "OK" : "FAIL")
                     + " well=" + dev.aell.voxymapaddon.client.map.FocusCompositor.wellRadius());
                  // фокус на самом игроке, близко: пол под ним с настоящими гранями, дыры закрыты крышкой
                  set(map2dScreen, "blocksPerPixel", 0.08);
               }

               if (m2dPhaseTick == 520) {
                  m2dShot(mc, "m2d-focus-self");
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setFocusSize(120.0, true);
                  map2dScreen.set2D(true);
                  nextPhase();
               }
            }
            case "focus-gap" -> {
               // камень вокруг игрока в 4 слоя: нижний остаётся, верхние в вырезе убираются — у нижнего нет верхней грани
               // (Voxy не строит граней между блоками). Снимки без заливки дыр и с ней — сравнение tools/gapcount.py
               if (m2dPhaseTick == 1) {
                  mc.player.connection.sendCommand("fill ~-6 ~-1 ~-6 ~6 ~3 ~6 minecraft:stone");
                  mc.player.connection.sendCommand("fill ~ ~ ~ ~ ~1 ~ minecraft:air");
                  map2dScreen.setLayers(false);
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 0.06);
                  System.setProperty("voxymap.focusAt", mc.player.getX() + "," + (mc.player.getY() + 0.9) + "," + mc.player.getZ());
                  dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(null, null);
                  System.setProperty("voxymap.noGapFill", "1");
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-gap-nofill");
                  System.clearProperty("voxymap.noGapFill");
               }

               if (m2dPhaseTick == 330) {
                  m2dShot(mc, "m2d-gap-fill");
                  log("contract focus-gap " + (dev.aell.voxymapaddon.client.map.FocusCompositor.composites() > 0 ? "OK" : "FAIL"));
                  System.clearProperty("voxymap.focusAt");
                  mc.player.connection.sendCommand("fill ~-6 ~-1 ~-6 ~6 ~3 ~6 minecraft:air");
                  map2dScreen.set2D(true);
                  nextPhase();
               }
            }
            case "focus-layers" -> {
               // фокус вместе со «Слоями» (срез выше цели): шесть снимков подряд — не пропадает ли мир через кадр
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", -19.5);
                  set(map2dScreen, "viewCenterY", 72.9);
                  set(map2dScreen, "viewCenterZ", 278.5);
                  set(map2dScreen, "blocksPerPixel", 0.09);
                  System.setProperty("voxymap.focusAt", "-19.5,72.9,278.5");
                  dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(null, null);
                  map2dScreen.setLayers(true);
                  map2dScreen.setSliceAuto(false);
                  map2dScreen.setSlice(117);
               }

               if (m2dPhaseTick >= 240 && m2dPhaseTick < 252 && (m2dPhaseTick - 240) % 2 == 0) {
                  m2dShot(mc, "m2d-fl-" + (m2dPhaseTick - 240) / 2);
               }

               if (m2dPhaseTick == 252) {
                  // то же на своём игроке (камера следует за ним), срез на 48 блоков выше
                  System.clearProperty("voxymap.focusAt");
                  map2dScreen.setSlice(net.minecraft.util.Mth.floor(mc.player.getY()) + 48);
               }

               if (m2dPhaseTick >= 420 && m2dPhaseTick < 432 && (m2dPhaseTick - 420) % 2 == 0) {
                  m2dShot(mc, "m2d-fs-" + (m2dPhaseTick - 420) / 2);
               }

               if (m2dPhaseTick == 440) {
                  log("contract focus-layers " + (dev.aell.voxymapaddon.client.map.MapLayers.active() ? "OK" : "FAIL"));
                  System.clearProperty("voxymap.focusAt");
                  map2dScreen.setLayers(false);
                  map2dScreen.setSliceAuto(true);
                  map2dScreen.set2D(true);
                  nextPhase();
               }
            }
            case "ui-lts" -> {
               // перенос из LTS 1.0.8: настройки (оба оформления), справка по клавишам, «Объекты», маршрут
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.AELL);
                  java.lang.reflect.Method open = MapScreen.class.getDeclaredMethod("settingsPanel");
                  open.setAccessible(true);
                  Object settings = open.invoke(map2dScreen);
                  settings.getClass().getMethod("reopen").invoke(settings);
                  setField(map2dScreen, "settingsOpen", true);
               }

               if (m2dPhaseTick == 30) {
                  m2dShot(mc, "m2d-lts-settings-aell");
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.VANILLA);
               }

               if (m2dPhaseTick == 45) {
                  m2dShot(mc, "m2d-lts-settings-vanilla");
                  setField(map2dScreen, "settingsOpen", false);
               }

               if (m2dPhaseTick == 60) {
                  m2dShot(mc, "m2d-lts-map-vanilla");
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.AELL);
                  setField(map2dScreen, "helpOpen", true);
               }

               if (m2dPhaseTick == 75) {
                  m2dShot(mc, "m2d-lts-help");
                  setField(map2dScreen, "helpOpen", false);
                  Object panel = field(map2dScreen, "waypointPanel");
                  panel.getClass().getMethod("open").invoke(panel);
               }

               if (m2dPhaseTick == 95) {
                  m2dShot(mc, "m2d-lts-objects");
                  Object panel = field(map2dScreen, "waypointPanel");
                  panel.getClass().getMethod("toggle").invoke(panel);
                  map2dScreen.set2D(false);
                  boolean started = dev.aell.voxymapaddon.client.nav.Navigator.start(mc, new dev.aell.voxymapaddon.client.nav.Navigator.Target(
                     "test", mc.player.getX() + 120.0, mc.player.getY(), mc.player.getZ() + 60.0, dev.aell.voxymapaddon.client.map.MinimapRenderer.currentWorldId(mc)));
                  log("contract route-start " + (started ? "OK" : "FAIL"));
                  set(map2dScreen, "blocksPerPixel", 0.6);
               }

               if (m2dPhaseTick == 400) {
                  m2dShot(mc, "m2d-lts-route");
                  var route = dev.aell.voxymapaddon.client.nav.Navigator.route();
                  log("contract route-planned " + (route != null && dev.aell.voxymapaddon.client.nav.Navigator.polyline().size() >= 2 ? "OK" : "FAIL")
                     + " status=" + dev.aell.voxymapaddon.client.nav.Navigator.status() + " points=" + dev.aell.voxymapaddon.client.nav.Navigator.polyline().size());
                  dev.aell.voxymapaddon.client.nav.Navigator.stop(mc);
                  map2dScreen.set2D(true);
                  nextPhase();
               }
            }
            case "ui-vanilla" -> {
               // ванильное оформление: вся карта, «Объекты», справка, настройки, 3D с фокусом
               var V = dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.VANILLA;
               if (m2dPhaseTick == 1) {
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(V);
                  map2dScreen.set2D(true);
               }

               if (m2dPhaseTick == 20) {
                  m2dShot(mc, "m2d-van-map2d");
                  Object panel = field(map2dScreen, "waypointPanel");
                  panel.getClass().getMethod("open").invoke(panel);
               }

               if (m2dPhaseTick == 35) {
                  m2dShot(mc, "m2d-van-objects");
                  Object panel = field(map2dScreen, "waypointPanel");
                  panel.getClass().getMethod("toggle").invoke(panel);
                  setField(map2dScreen, "helpOpen", true);
               }

               if (m2dPhaseTick == 50) {
                  m2dShot(mc, "m2d-van-help");
                  setField(map2dScreen, "helpOpen", false);
                  java.lang.reflect.Method open = MapScreen.class.getDeclaredMethod("settingsPanel");
                  open.setAccessible(true);
                  Object settings = open.invoke(map2dScreen);
                  settings.getClass().getMethod("reopen").invoke(settings);
                  setField(map2dScreen, "settingsOpen", true);
               }

               if (m2dPhaseTick == 65) {
                  m2dShot(mc, "m2d-van-settings");
                  setField(map2dScreen, "settingsOpen", false);
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", -19.5);
                  set(map2dScreen, "viewCenterY", 72.9);
                  set(map2dScreen, "viewCenterZ", 278.5);
                  set(map2dScreen, "blocksPerPixel", 0.09);
                  System.setProperty("voxymap.focusAt", "-19.5,72.9,278.5");
                  dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(null, null);
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-van-3d");
                  System.clearProperty("voxymap.focusAt");
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.AELL);
                  log("contract ui-vanilla OK");
                  map2dScreen.set2D(true);
                  nextPhase();
               }
            }
            case "focus-spot" -> {
               // фокус на кэше VanillaSquad у нуля (здание у -20 / 72 / 278 — по снимку игрока): цель — точка, камера на ней
               String spot = System.getProperty("voxymap.focusSpot", "-19.5,72.9,278.5");
               String[] p = spot.split(",");
               double sx = Double.parseDouble(p[0]);
               double sy = Double.parseDouble(p[1]);
               double sz = Double.parseDouble(p[2]);
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(false);
                  map2dScreen.set2D(false);
                  dev.aell.voxymapaddon.client.map.PlayerFocus.setEnabled(false);
                  set(map2dScreen, "viewCenterX", sx);
                  set(map2dScreen, "viewCenterY", sy);
                  set(map2dScreen, "viewCenterZ", sz);
                  set(map2dScreen, "blocksPerPixel", 0.09);
               }

               if (m2dPhaseTick == 240) {
                  m2dShot(mc, "m2d-spot-off");
                  System.setProperty("voxymap.focusAt", spot);
                  dev.aell.voxymapaddon.client.map.PlayerFocus.focusOn(null, null);
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-spot-on");
                  set(map2dScreen, "blocksPerPixel", 0.02);
               }

               if (m2dPhaseTick == 360) {
                  m2dShot(mc, "m2d-spot-close");
                  set(map2dScreen, "blocksPerPixel", 0.4);
               }

               if (m2dPhaseTick == 410) {
                  m2dShot(mc, "m2d-spot-far");
                  log("contract focus-spot " + (dev.aell.voxymapaddon.client.map.FocusCompositor.composites() > 0 ? "OK" : "FAIL"));
                  System.clearProperty("voxymap.focusAt");
                  map2dScreen.set2D(true);
                  nextPhase();
               }
            }
            case "3d-flicker" -> {
               // мигание 3D: камера на обычном удалении, между снимками — поворот на 0.0015 рад (меньше пикселя на краю).
               // При споре глубины соседние снимки различаются пятнами по всей карте; сравнение — tools/flicker.py
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(false);
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", Double.parseDouble(System.getProperty("voxymap.flickerBpp", "0.7")));
               }

               if (m2dPhaseTick >= 220 && (m2dPhaseTick - 220) % 12 == 0) {
                  int n = (m2dPhaseTick - 220) / 12;
                  if (n < 8) {
                     m2dShot(mc, "m2d-flicker-" + n);
                     log(String.format(java.util.Locale.ROOT, "flicker shot %d near=%.2f fix=%s", n,
                        dev.aell.voxymapaddon.client.map.VoxyMapCameraController.depthNear(), System.getProperty("voxymap.nearFix", "true")));
                     Field yaw = MapScreen.class.getDeclaredField("viewYaw");
                     yaw.setAccessible(true);
                     yaw.setDouble(map2dScreen, yaw.getDouble(map2dScreen) + 0.0015);
                  } else {
                     map2dScreen.set2D(true);
                     nextPhase();
                  }
               }
            }
            case "dims" -> {
               // переключатель измерений слева: своя «папка сервера» в run/.bobby со ссылками на тестовый кэш —
               // Незер текущего мира и второй мир; Энд без кэша — «Карта отсутствует»
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  map2dScreen.setLayers(false);
                  map2dScreen.setCave(false);
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 2.0);
                  String source = System.getProperty("bobbymap.source");
                  var key = dev.aell.voxymapaddon.client.bobby.WorldKey.of(mc, mc.level);
                  Path server = mc.gameDirectory.toPath().resolve(".bobby").resolve(dev.aell.voxymapaddon.client.bobby.WorldKey.safe(key.server()));
                  Path[] links = {
                     server.resolve(Long.toString(key.seedHash())).resolve("minecraft").resolve("the_nether"),
                     server.resolve(Long.toString(key.seedHash() + 7)).resolve("minecraft").resolve("overworld")
                  };
                  for (Path link : links) {
                     Files.createDirectories(link.getParent());
                     if (!Files.exists(link, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        Files.createSymbolicLink(link, Path.of(source));
                     }
                  }

                  m2dDims = server;
                  // дальше кэш ищется как у игрока — по папкам .bobby (текущий движок уже открыт на тестовом кэше)
                  System.clearProperty("bobbymap.source");
                  dev.aell.voxymapaddon.client.map.MapWorlds.refresh();
                  dev.aell.voxymapaddon.client.map.MapWorlds.list();
               }

               if (m2dPhaseTick == 40) {
                  var list = dev.aell.voxymapaddon.client.map.MapWorlds.list();
                  for (var e : list) {
                     log("dims entry " + e.key().seedHash() + " " + e.key().dimension() + " '" + e.label() + "' '" + e.detail() + "' regions=" + e.regions() + " current=" + e.current());
                  }

                  boolean ok = m2dDimRow("minecraft:the_nether", false) >= 0 && m2dDimRow("minecraft:the_end", false) >= 0 && m2dDimRow("minecraft:overworld", true) >= 0;
                  log("contract dims-list " + (ok ? "OK" : "FAIL") + " entries=" + list.size());
                  m2dOpenDims(mc);
               }

               if (m2dPhaseTick == 60) {
                  m2dShot(mc, "m2d-dims-list");
                  m2dClickDimRow(mc, m2dDimRow("minecraft:the_nether", false));
                  double x = doubleField(map2dScreen, "viewCenterX");
                  log("contract dims-scale " + (Math.abs(x - cx / 8.0) < 1.0 ? "OK" : "FAIL") + " x=" + x);
               }

               if (m2dPhaseTick == 180) {
                  m2dShot(mc, "m2d-dims-nether");
                  var shown = map2dScreen.viewedEntry();
                  var other = dev.aell.voxymapaddon.client.map.Map2dEngine.view(shown == null ? null : shown.key());
                  boolean ok = shown != null && shown.key().dimension().getPath().equals("the_nether") && other != dev.aell.voxymapaddon.client.map.Map2dEngine.get()
                     && other.tiles().drawnTiles() > 0;
                  log("contract dims-nether " + (ok ? "OK" : "FAIL") + " drawn=" + (other == null ? -1 : other.tiles().drawnTiles()));
                  m2dOpenDims(mc);
               }

               if (m2dPhaseTick == 190) {
                  m2dClickDimRow(mc, m2dDimRow("minecraft:the_end", false));
               }

               if (m2dPhaseTick == 200) {
                  m2dShot(mc, "m2d-dims-missing");
                  Field f = MapScreen.class.getDeclaredField("missingMapAt");
                  f.setAccessible(true);
                  log("contract dims-missing " + (f.getLong(map2dScreen) != 0L ? "OK" : "FAIL"));
                  m2dOpenDims(mc);
               }

               if (m2dPhaseTick == 210) {
                  m2dClickDimRow(mc, m2dDimRow("minecraft:overworld", true));
               }

               if (m2dPhaseTick == 330) {
                  m2dShot(mc, "m2d-dims-world2");
                  var shown = map2dScreen.viewedEntry();
                  log("contract dims-world2 " + (shown != null && !shown.detail().isEmpty() ? "OK" : "FAIL") + " " + (shown == null ? "-" : shown.detail()));
                  // 3D выбранного измерения: Voxy переключается на хранилище этого мира; без Voxy 3D нет — остаётся 2D
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 0.7);
                  map2dScreen.set2D(false);
                  if (!dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                     log("contract no-voxy-stays-2d " + (map2dScreen.is2D() ? "OK" : "FAIL"));
                  }
               }

               if (m2dPhaseTick == 340 && dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                  // мир игрока меняется, пока показан чужой: Voxy должен записать это в своё хранилище, не в показанное
                  mc.player.connection.sendCommand("fill ~-6 ~1 ~-6 ~6 ~1 ~6 minecraft:glass");
               }

               if (m2dPhaseTick == 440 && dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                  log("info foreign-ingest-redirect " + (dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.redirected() > 0 ? "hit" : "not-triggered")
                     + " redirected=" + dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.redirected());
                  mc.player.connection.sendCommand("fill ~-6 ~1 ~-6 ~6 ~1 ~6 minecraft:air");
               }

               if (m2dPhaseTick == 445 && dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                  // чужой мир над тем местом, где стоит игрок: его красной крыши (она в мире игрока) здесь быть не должно
                  set(map2dScreen, "viewCenterX", mc.player.getX());
                  set(map2dScreen, "viewCenterZ", mc.player.getZ());
                  set(map2dScreen, "blocksPerPixel", 0.25);
               }

               if (m2dPhaseTick == 560 && dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                  m2dShot(mc, "m2d-dims-3d-world2-player");
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 0.7);
               }

               if (m2dPhaseTick == 336 && dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                  var shown = map2dScreen.viewedEntry();
                  var foreign = dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.shown();
                  log("contract litematica-hidden " + (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("litematica")
                     || dev.aell.voxymapaddon.client.map.MapViewState.litematicaHidden.get() > 0 ? "OK" : "FAIL")
                     + " calls=" + dev.aell.voxymapaddon.client.map.MapViewState.litematicaHidden.get());
                  log("contract dims-3d-foreign " + (shown != null && !map2dScreen.is2D() && shown.key().equals(foreign)
                     && dev.aell.voxymapaddon.client.map.MapViewState.foreign3D ? "OK" : "FAIL") + " shown=" + (foreign == null ? "-" : foreign.dimension() + "/" + foreign.seedHash()));
               }

               if (m2dPhaseTick == 860) {
                  if (dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                     m2dShot(mc, "m2d-dims-3d-world2");
                  }

                  // Незер в 3D: фон — туман Незера, а не небо обычного мира
                  int row = m2dDimRow("minecraft:the_nether", false);
                  var list = dev.aell.voxymapaddon.client.map.MapWorlds.list();
                  if (row >= 0 && row < list.size()) {
                     map2dScreen.viewDimension(list.get(row));
                  }

                  map2dScreen.set2D(false);
               }

               if (m2dPhaseTick == 1000) {
                  if (dev.aell.voxymapaddon.client.map.VoxyPresence.voxy()) {
                     m2dShot(mc, "m2d-dims-3d-nether");
                     log("contract dims-nether-backdrop " + (dev.aell.voxymapaddon.client.map.DimensionBackdrop.fogColor() == 0x330808 ? "OK" : "FAIL"));
                  }

                  map2dScreen.viewDimension(null);
               }

               if (m2dPhaseTick == 1003) {
                  log("contract dims-3d-restore " + (dev.aell.voxymapaddon.client.bobby.ForeignVoxyView.shown() == null && !dev.aell.voxymapaddon.client.map.MapViewState.foreign3D
                     && map2dScreen.viewedEntry() == null ? "OK" : "FAIL"));
                  System.setProperty("voxymap.animLog", "true");
                  map2dScreen.set2D(true);
               }

               if (m2dPhaseTick == 466 || m2dPhaseTick == 1008) {
                  // ряд «Поверхность / Пещеры» выезжает под 3D/2D — середина анимации
                  m2dShot(mc, "m2d-cave-row-" + (m2dPhaseTick - 1005));
               }

               if (m2dPhaseTick == 1014) {
                  System.clearProperty("voxymap.animLog");
               }

               if (m2dPhaseTick == 1035) {
                  // «Пещеры» в колонке справа под 3D/2D: щелчок по правой половине выехавшего ряда
                  Object bar = field(map2dScreen, "modeBar");
                  int bx = intField(bar, "bx");
                  int bw = intField(bar, "bw");
                  clickAbs(mc, bx + bw * 0.75, intField(bar, "by") + 22 + 4 + 11);
                  log("contract caves-right " + (map2dScreen.cave() ? "OK" : "FAIL"));
               }

               if (m2dPhaseTick == 1065) {
                  m2dShot(mc, "m2d-caves-hint");
                  log(String.format(java.util.Locale.ROOT, "contract caves-hint %s hint=%.2f layersEnabled=%s", map2dScreen.caveHint() > 0.9F ? "OK" : "FAIL",
                     map2dScreen.caveHint(), map2dScreen.layersEnabled()));
               }

               if (m2dPhaseTick == 1275) {
                  m2dShot(mc, "m2d-caves-faded");
                  log(String.format(java.util.Locale.ROOT, "contract caves-fade %s hint=%.2f", map2dScreen.caveHint() == 0.0F ? "OK" : "FAIL", map2dScreen.caveHint()));
                  map2dScreen.setCave(false);
                  try (var walk = Files.walk((Path)m2dDims)) {
                     walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                  }

                  nextPhase();
               }
            }
            case "ui-column" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 2.0);
                  map2dScreen.setLayers(true);
               }

               if (m2dPhaseTick == 30) {
                  // поле высоты: начать ввод, набрать 70, Enter
                  Object bar = field(map2dScreen, "modeBar");
                  java.lang.reflect.Method start = bar.getClass().getDeclaredMethod("startEditing");
                  start.setAccessible(true);
                  start.invoke(bar);
                  var typed = bar.getClass().getMethod("charTyped", int.class);
                  var key = bar.getClass().getMethod("keyPressed", int.class);
                  key.invoke(bar, 42);
                  key.invoke(bar, 42);
                  key.invoke(bar, 42);
                  typed.invoke(bar, (int)'7');
                  typed.invoke(bar, (int)'0');
                  key.invoke(bar, 40);
                  log("contract slice-input " + (map2dScreen.slice() == 70 ? "OK" : "FAIL") + " slice=" + map2dScreen.slice());
               }

               if (m2dPhaseTick == 80) {
                  m2dShot(mc, "m2d-ui-column");
                  nextPhase();
               }
            }
            case "map-grid" -> {
               // сетка ванильных карт: щелчок по «Карты» в колонке справа, пунктир на 2D, масштаб 1:4, свой цвет, настройки
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 1.0);
                  if (dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridEnabled()) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.toggleMapGrid();
                  }
               }

               if (m2dPhaseTick == 30) {
                  // настоящий щелчок: правая половина ряда «Чанки | Карты»
                  Object bar = field(map2dScreen, "modeBar");
                  java.util.List<?> hits = (java.util.List<?>)field(bar, "hits");
                  int bx = intField(bar, "bx");
                  int bw = intField(bar, "bw");
                  int half = (bw - 4) / 2;
                  Object hit = null;
                  for (Object h : hits) {
                     var rc = h.getClass();
                     java.lang.reflect.Method x0 = rc.getDeclaredMethod("x0");
                     x0.setAccessible(true);
                     if ((int)x0.invoke(h) == bx + half + 4) {
                        hit = h;
                     }
                  }

                  if (hit == null) {
                     log("contract map-grid-button FAIL no hit");
                  } else {
                     java.lang.reflect.Method y0 = hit.getClass().getDeclaredMethod("y0");
                     y0.setAccessible(true);
                     double hx = bx + half + 4 + (bw - half - 4) / 2.0;
                     double hy = (int)y0.invoke(hit) + 11;
                     clickAbs(mc, hx, hy);
                     log("contract map-grid-button " + (dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridEnabled() ? "OK" : "FAIL") + " at " + hx + "," + hy);
                  }
               }

               if (m2dPhaseTick == 60) {
                  m2dShot(mc, "m2d-mapgrid");
                  if (!dev.aell.voxymapaddon.client.map.VoxyMapSettings.chunkGridEnabled()) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.toggleChunkGrid();
                  }
                  // вблизи у границы x = -4416 (−34.5·128): толстый пунктир
                  set(map2dScreen, "viewCenterX", -4416.0);
                  set(map2dScreen, "viewCenterZ", -7360.0);
                  set(map2dScreen, "blocksPerPixel", 0.4);
               }

               if (m2dPhaseTick == 120) {
                  m2dShot(mc, "m2d-mapgrid-near");
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 6.0);
               }

               if (m2dPhaseTick == 240) {
                  m2dShot(mc, "m2d-mapgrid-far");
                  for (int i = 0; i < 2; i++) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.cycleMapGridScale();
                  }

                  boolean bad = dev.aell.voxymapaddon.client.map.VoxyMapSettings.setMapGridColor("zz");
                  boolean good = dev.aell.voxymapaddon.client.map.VoxyMapSettings.setMapGridColor("#33CCFF");
                  log("contract map-grid-color " + (!bad && good && dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridColor() == 0xFF33CCFF ? "OK" : "FAIL"));
                  log("contract map-grid-scale " + (dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridScale().blocks() == 512 ? "OK" : "FAIL"));
               }

               if (m2dPhaseTick == 300) {
                  m2dShot(mc, "m2d-mapgrid-scale4");
                  java.lang.reflect.Method open = MapScreen.class.getDeclaredMethod("settingsPanel");
                  open.setAccessible(true);
                  Object settings = open.invoke(map2dScreen);
                  settings.getClass().getMethod("reopen").invoke(settings);
                  setField(settings, "search", "сетк");
                  setField(map2dScreen, "settingsOpen", true);
               }

               if (m2dPhaseTick == 340) {
                  m2dShot(mc, "m2d-mapgrid-settings");
                  setField(map2dScreen, "settingsOpen", false);
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.VANILLA);
               }

               if (m2dPhaseTick == 370) {
                  m2dShot(mc, "m2d-mapgrid-vanilla");
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.setUiDesign(dev.aell.voxymapaddon.client.map.VoxyMapSettings.UiDesign.AELL);
                  while (dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridScale() != dev.aell.voxymapaddon.client.map.VoxyMapSettings.MapGridScale.SCALE_1_1) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.cycleMapGridScale();
                  }

                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.resetMapGridColor();
                  if (dev.aell.voxymapaddon.client.map.VoxyMapSettings.chunkGridEnabled()) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.toggleChunkGrid();
                  }
                  dev.aell.voxymapaddon.client.map.VoxyMapSettings.toggleMapGrid();
                  nextPhase();
               }
            }
            case "map-marks" -> {
               // режим карт: плитка «Разметить карту» в меню ПКМ, 4 угловые метки группой, выделение по клеткам карт с
               // золотой подсветкой, вкладка «Карты» в настройках, группа в «Объектах», голограмма блока в мире
               String world = dev.aell.voxymapaddon.client.map.MinimapRenderer.currentWorldId(mc);
               double gw = mc.getWindow().getGuiScaledWidth();
               double gh = mc.getWindow().getGuiScaledHeight();
               if (m2dPhaseTick == 1) {
                  dev.aell.voxymapaddon.client.map.MapMarks.removeAll(world);
                  // витрина: старые метки стенда («Зона …») прячутся до конца шага, эхо команд в чате выключено
                  for (var w : dev.aell.voxymapaddon.client.map.WaypointManager.forWorld(world)) {
                     if (w.name().startsWith("Зона")) {
                        m2dHiddenMarks.put(w.id(), dev.aell.voxymapaddon.client.map.WaypointPrefs.display(w.id()));
                        dev.aell.voxymapaddon.client.map.WaypointPrefs.setDisplay(w.id(), dev.aell.voxymapaddon.client.map.WaypointDisplay.HIDDEN);
                     }
                  }

                  mc.player.connection.sendCommand("gamerule sendCommandFeedback false");
                  map2dScreen.set2D(true);
                  set(map2dScreen, "viewCenterX", cx);
                  set(map2dScreen, "viewCenterZ", cz);
                  set(map2dScreen, "blocksPerPixel", 1.2);
                  if (!dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridEnabled()) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.toggleMapGrid();
                  }
               }

               if (m2dPhaseTick == 30) {
                  java.lang.reflect.Method open = MapScreen.class.getDeclaredMethod("openContextMenu", double.class, double.class);
                  open.setAccessible(true);
                  open.invoke(map2dScreen, gw * 0.55, gh * 0.85);
               }

               if (m2dPhaseTick == 50) {
                  m2dShot(mc, "m2d-marks-menu");
                  Object menu = field(map2dScreen, "contextMenu");
                  java.lang.reflect.Method isOpen = menu.getClass().getDeclaredMethod("isOpen");
                  isOpen.setAccessible(true);
                  boolean opened = (boolean)isOpen.invoke(menu);
                  int mx0 = intField(menu, "x");
                  int my0 = intField(menu, "y");
                  int mw = intField(menu, "w");
                  log("contract map-marks-menu " + (opened ? "OK" : "FAIL"));
                  // настоящий щелчок по плитке (первая строка меню: шапка 18 + 2, плитка 24)
                  clickAbs(mc, mx0 + mw / 2.0, my0 + 18 + 2 + 12);
                  var groups = dev.aell.voxymapaddon.client.map.MapMarks.forWorld(world);
                  boolean ok = groups.size() == 1 && groups.get(0).waypointIds.size() == 4 && (groups.get(0).x1 - groups.get(0).x0) == 128
                     && Math.floorMod(groups.get(0).x0 + 64, 128) == 0 && Math.floorMod(groups.get(0).z0 + 64, 128) == 0;
                  log("contract map-marks-create " + (ok ? "OK" : "FAIL") + " groups=" + groups.size()
                     + (groups.isEmpty() ? "" : " zone=" + groups.get(0).x0 + "," + groups.get(0).z0 + ".." + groups.get(0).x1 + "," + groups.get(0).z1));
               }

               if (m2dPhaseTick == 70) {
                  m2dShot(mc, "m2d-marks-placed");
                  setField(map2dScreen, "transientMessage", null);
                  // протягивание ПКМ: 2×2 клетки карт
                  double ax = gw * 0.30;
                  double ay = gh * 0.35;
                  double bx2 = gw * 0.62;
                  double by2 = gh * 0.72;
                  var info = new net.minecraft.client.input.MouseButtonInfo(3, 0);
                  map2dScreen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(ax, ay, info), false);
                  for (int i = 1; i <= 8; i++) {
                     double x = ax + (bx2 - ax) * i / 8.0;
                     double y = ay + (by2 - ay) * i / 8.0;
                     map2dScreen.mouseDragged(new net.minecraft.client.input.MouseButtonEvent(x, y, info), (bx2 - ax) / 8.0, (by2 - ay) / 8.0);
                  }

                  map2dScreen.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(bx2, by2, info));
                  Object sel = field(map2dScreen, "selection");
                  boolean maps = (boolean)field(map2dScreen, "selectionMaps");
                  log("contract map-marks-select " + (sel != null && maps ? "OK" : "FAIL") + " sel=" + (sel == null ? "null" : java.util.Arrays.toString((int[])sel)));
               }

               if (m2dPhaseTick == 100) {
                  m2dShot(mc, "m2d-marks-select-a");
               }

               if (m2dPhaseTick == 115) {
                  // полпериода мерцания спустя — кадр для сравнения
                  m2dShot(mc, "m2d-marks-select-b");
                  setField(map2dScreen, "selection", null);
                  java.lang.reflect.Method open = MapScreen.class.getDeclaredMethod("settingsPanel");
                  open.setAccessible(true);
                  Object settings = open.invoke(map2dScreen);
                  settings.getClass().getMethod("reopen").invoke(settings);
                  java.util.List<?> groups = (java.util.List<?>)field(settings, "groups");
                  int tab = -1;
                  for (int i = 0; i < groups.size(); i++) {
                     Object gr = groups.get(i);
                     java.lang.reflect.Method id = gr.getClass().getDeclaredMethod("id");
                     id.setAccessible(true);
                     if (id.invoke(gr) == dev.aell.voxymapaddon.client.gui.SettingsCatalog.Group.MAPS) {
                        tab = i;
                     }
                  }

                  java.lang.reflect.Method select = settings.getClass().getDeclaredMethod("selectTab", int.class);
                  select.setAccessible(true);
                  select.invoke(settings, tab);
                  setField(map2dScreen, "settingsOpen", true);
                  log("contract map-marks-tab " + (tab >= 0 ? "OK" : "FAIL") + " tab=" + tab);
               }

               if (m2dPhaseTick == 150) {
                  m2dShot(mc, "m2d-marks-settings");
                  setField(map2dScreen, "settingsOpen", false);
                  Object panel = field(map2dScreen, "waypointPanel");
                  panel.getClass().getMethod("open").invoke(panel);
               }

               if (m2dPhaseTick == 180) {
                  m2dShot(mc, "m2d-marks-objects");
                  Object panel = field(map2dScreen, "waypointPanel");
                  panel.getClass().getMethod("toggle").invoke(panel);
                  // голограмма: разметка клетки игрока, игрок у северо-восточного угла смотрит на него
                  dev.aell.voxymapaddon.client.map.MapMarks.removeAll(world);
                  int side = 128;
                  int i = dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(mc.player.getX(), side);
                  int j = dev.aell.voxymapaddon.client.map.MapMarks.cellIndex(mc.player.getZ(), side);
                  int x0 = dev.aell.voxymapaddon.client.map.MapMarks.cellMin(i, side);
                  int z0 = dev.aell.voxymapaddon.client.map.MapMarks.cellMin(j, side);
                  dev.aell.voxymapaddon.client.map.MapMarks.create(world, x0, z0, x0 + side, z0 + side, (x, z) -> Double.NaN, mc.player.getY());
                  int ex = x0 + side - 1;
                  int ez = z0;
                  int ty = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, ex, ez);
                  log("map-marks corner " + ex + "," + ty + "," + ez);
                  mc.setScreenAndShow(null);
                  // угол мап-арта из ковров (как в настоящей постройке): голограмма — тонкая пластинка ковра
                  mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d minecraft:white_carpet", ex - 6, ty, ez, ex, ty, ez + 6));
                  mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "fill %d %d %d %d %d %d minecraft:light_blue_carpet", ex - 6, ty, ez + 2, ex - 2, ty, ez + 6));
                  mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "tp @s %d %d %d facing %d %d %d", ex - 3, ty + 2, ez + 3, ex, ty, ez));
                  mc.gui.hud.getChat().clearMessages(false);
               }

               if (m2dPhaseTick == 260) {
                  Screenshot.grab(mc.gameDirectory, "m2d-marks-hologram.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
                  int drawn = dev.aell.voxymapaddon.client.map.MapMarkRenderer.lastDrawn;
                  log("contract map-marks-hologram " + (drawn == 4 ? "OK" : "FAIL") + " drawn=" + drawn + " " + dev.aell.voxymapaddon.client.map.MapMarkRenderer.lastSkip);
               }

               if (m2dPhaseTick == 280) {
                  dev.aell.voxymapaddon.client.map.MapMarks.removeAll(world);
                  m2dHiddenMarks.forEach(dev.aell.voxymapaddon.client.map.WaypointPrefs::setDisplay);
                  m2dHiddenMarks.clear();
                  mc.player.connection.sendCommand("gamerule sendCommandFeedback true");
                  if (dev.aell.voxymapaddon.client.map.VoxyMapSettings.mapGridEnabled()) {
                     dev.aell.voxymapaddon.client.map.VoxyMapSettings.toggleMapGrid();
                  }

                  mc.setScreenAndShow(map2dScreen);
                  nextPhase();
               }
            }
            case "select" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.setLayers(false);
                  int ccx = (int)Math.floor(cx) >> 4;
                  int ccz = (int)Math.floor(cz) >> 4;
                  Field f = MapScreen.class.getDeclaredField("selection");
                  f.setAccessible(true);
                  f.set(map2dScreen, new int[]{ccx - 6, ccz - 4, ccx + 5, ccz + 3});
               }

               if (m2dPhaseTick == 40) {
                  m2dShot(mc, "m2d-select");
                  java.lang.reflect.Method act = MapScreen.class.getDeclaredMethod("selectionAction", String.class);
                  act.setAccessible(true);
                  String world = dev.aell.voxymapaddon.client.bobby.WorldId.of(mc.level).getWorldId();
                  m2dMarksBefore = dev.aell.voxymapaddon.client.map.WaypointManager.forWorld(world).size();
                  act.invoke(map2dScreen, "area");
                  log("select area clipboard: " + mc.keyboardHandler.getClipboard());
                  act.invoke(map2dScreen, "shot");
                  act.invoke(map2dScreen, "marks");
                  int after = dev.aell.voxymapaddon.client.map.WaypointManager.forWorld(world).size();
                  log("contract select-marks " + (after == m2dMarksBefore + 4 ? "OK" : "FAIL") + " " + m2dMarksBefore + " -> " + after);
               }

               if (m2dPhaseTick == 140) {
                  Field f = MapScreen.class.getDeclaredField("selection");
                  f.setAccessible(true);
                  f.set(map2dScreen, null);
               }

               if (m2dPhaseTick == 150) {
                  m2dShot(mc, "m2d-marks-2d");
               }

               if (m2dPhaseTick == 160) {
                  java.io.File[] shots = Path.of(mc.gameDirectory.getPath(), "screenshots").toFile().listFiles((d, n) -> n.startsWith("voxymap-area-"));
                  java.io.File newest = shots == null ? null : java.util.Arrays.stream(shots).max(java.util.Comparator.comparingLong(java.io.File::lastModified)).orElse(null);
                  boolean fresh = newest != null && System.currentTimeMillis() - newest.lastModified() < 60_000L;
                  log("contract select-screenshot " + (fresh ? "OK " + newest.getName() : "FAIL"));
                  nextPhase();
               }
            }
            case "f1" -> {
               if (m2dPhaseTick == 1) {
                  java.lang.reflect.Method hide = MapScreen.class.getDeclaredMethod("setUiHidden", boolean.class);
                  hide.setAccessible(true);
                  hide.invoke(map2dScreen, true);
               }

               if (m2dPhaseTick == 30) {
                  m2dShot(mc, "m2d-f1");
                  java.lang.reflect.Method hide = MapScreen.class.getDeclaredMethod("setUiHidden", boolean.class);
                  hide.setAccessible(true);
                  hide.invoke(map2dScreen, false);
                  nextPhase();
               }
            }
            case "ui-new" -> {
               // выпадающий список меток (середина раскрытия и раскрыт) и раздел «Клавиши» в настройках
               Object panel = field(map2dScreen, "waypointPanel");
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(true);
                  panel.getClass().getMethod("open").invoke(panel);
               }

               if (m2dPhaseTick == 3) {
                  m2dShot(mc, "m2d-wp-opening");
               }

               if (m2dPhaseTick == 20) {
                  m2dShot(mc, "m2d-wp-open");
                  boolean open = (Boolean)panel.getClass().getMethod("isOpen").invoke(panel);
                  log("contract wp-dropdown " + (open ? "OK" : "FAIL"));
                  panel.getClass().getMethod("toggle").invoke(panel);
               }

               if (m2dPhaseTick == 30) {
                  java.lang.reflect.Method open = MapScreen.class.getDeclaredMethod("settingsPanel");
                  open.setAccessible(true);
                  Object settings = open.invoke(map2dScreen);
                  settings.getClass().getMethod("reopen").invoke(settings);
                  setField(map2dScreen, "settingsOpen", true);
                  @SuppressWarnings("unchecked")
                  List<dev.aell.voxymapaddon.client.ui.SettingsModel.Group> groups = (List<dev.aell.voxymapaddon.client.ui.SettingsModel.Group>)field(settings, "groups");
                  int tab = -1;
                  for (int i = 0; i < groups.size(); i++) {
                     if (groups.get(i).id() == dev.aell.voxymapaddon.client.gui.SettingsCatalog.Group.KEYS) {
                        tab = i;
                     }
                  }

                  setField(settings, "tab", tab);
                  log("contract keys-tab " + (tab >= 0 ? "OK" : "FAIL") + " tab=" + tab + " items=" + (tab >= 0 ? groups.get(tab).items().size() : 0));
               }

               if (m2dPhaseTick == 50) {
                  m2dShot(mc, "m2d-keys");
                  boolean unbound = dev.aell.voxymapaddon.client.VoxyMapClient.keyMappings().stream()
                     .filter(k -> k.getName().equals("key.voxymapaddon.add_waypoint"))
                     .allMatch(k -> k.getDefaultKey().equals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN));
                  log("contract add-waypoint-unbound " + (unbound ? "OK" : "FAIL"));
                  setField(map2dScreen, "settingsOpen", false);
                  map2dScreen.set2D(false);
               }

               if (m2dPhaseTick == 70) {
                  // плавность ряда «Поверхность / Пещеры»: каждый кадр в журнал (anim cave-row)
                  System.setProperty("voxymap.animLog", "true");
                  map2dScreen.set2D(true);
               }

               if (m2dPhaseTick == 85) {
                  System.clearProperty("voxymap.animLog");
                  // правый щелчок по строке «Игроки рядом» — меню игрока с «Фокус»
                  @SuppressWarnings("unchecked")
                  List<Object[]> rows = (List<Object[]>)field(map2dScreen, "playerListRows");
                  if (!rows.isEmpty()) {
                     Object[] row = rows.get(0);
                     double x = (Integer)row[1] + 30;
                     double y = (Integer)row[2] + (Integer)row[4] / 2.0;
                     var screen = mc.gui.screen();
                     screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(3, 0)), false);
                     screen.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(3, 0)));
                  }

                  Object menu = field(map2dScreen, "contextMenu");
                  java.lang.reflect.Method isOpen = menu.getClass().getDeclaredMethod("isOpen");
                  isOpen.setAccessible(true);
                  log("contract player-menu " + ((Boolean)isOpen.invoke(menu) ? "OK" : "FAIL") + " rows=" + rows.size());
               }

               if (m2dPhaseTick == 95) {
                  m2dShot(mc, "m2d-player-menu");
                  Object menu = field(map2dScreen, "contextMenu");
                  java.lang.reflect.Method close = menu.getClass().getDeclaredMethod("close");
                  close.setAccessible(true);
                  close.invoke(menu);
                  nextPhase();
               }
            }
            case "compass" -> {
               if (m2dPhaseTick == 1) {
                  map2dScreen.set2D(false);
                  set(map2dScreen, "viewYaw", 1.1);
               }

               java.lang.reflect.Method angle = MapScreen.class.getDeclaredMethod("northAngle");
               angle.setAccessible(true);
               if (m2dPhaseTick == 30) {
                  log(String.format(java.util.Locale.ROOT, "compass before %.1f deg", Math.toDegrees((Double)angle.invoke(map2dScreen))));
                  java.lang.reflect.Method align = MapScreen.class.getDeclaredMethod("alignNorth");
                  align.setAccessible(true);
                  align.invoke(map2dScreen);
               }

               if (m2dPhaseTick == 120) {
                  double deg = Math.toDegrees((Double)angle.invoke(map2dScreen));
                  log(String.format(java.util.Locale.ROOT, "contract compass-north %s after %.1f deg", Math.abs(deg) < 3.0 ? "OK" : "FAIL", deg));
                  m2dShot(mc, "m2d-compass");
                  nextPhase();
               }
            }
            case "cap-fp" -> {
               // крышка среза в обычном виде от первого лица: игрок висит над землёй и смотрит вниз
               if (m2dPhaseTick == 1) {
                  mc.setScreenAndShow(null);
                  mc.player.getAbilities().flying = true;
                  mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "tp @s %.1f %d %.1f 0 90", mc.player.getX(), mc.player.getBlockY() + 14, mc.player.getZ()));
               }

               if (m2dPhaseTick == 40) {
                  dev.aell.voxymapaddon.client.map.MapLayers.debugForce(true, mc.player.getBlockY() - 16, mc.player.getX(), mc.player.getZ());
               }

               if (m2dPhaseTick == 240) {
                  m2dShot(mc, "m2d-cap-fp");
                  dev.aell.voxymapaddon.client.map.MapLayers.debugForce(false, 0, 0, 0);
                  nextPhase();
               }
            }
            default -> {
               if (m2dPhaseTick > 40) {
                  log("DONE");
                  Files.write(Path.of(mc.gameDirectory.getPath(), "voxymap-selftest.txt"), report);
                  stage = 6;
                  mc.stop();
               }
            }
         }
      } catch (ReflectiveOperationException | IOException e) {
         log("2d test FAIL " + e);
      }
   }

   /** Поворот модели игрока на 2D-карте: снимки при взгляде на юг (0), восток (-90), север (180), запад (90). */
   private static void modelTest(Minecraft mc) {
      try {
         float[] yaws = {0.0F, -90.0F, 180.0F, 90.0F};
         if (ticks == 2) {
            mc.player.connection.sendCommand("time set 6000");
            map2dScreen = new MapScreen();
            mc.setScreenAndShow(map2dScreen);
         }

         if (ticks == 6) {
            set(map2dScreen, "viewCenterX", mc.player.getX());
            set(map2dScreen, "viewCenterZ", mc.player.getZ());
            set(map2dScreen, "blocksPerPixel", 0.125);
         }

         int i = (ticks - 20) / 40;
         if (ticks >= 20 && i < yaws.length) {
            mc.player.setYRot(yaws[i]);
            mc.player.yRotO = yaws[i];
            mc.player.setYBodyRot(yaws[i]);
            mc.player.yBodyRotO = yaws[i];
            mc.player.setYHeadRot(yaws[i]);
            mc.player.yHeadRotO = yaws[i];
            if ((ticks - 20) % 40 == 39) {
               Screenshot.grab(mc.gameDirectory, "model" + (int)yaws[i] + ".png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
               log("model shot yaw " + yaws[i]);
            }
         }

         if (ticks > 20 + yaws.length * 40 + 20) {
            log("DONE");
            Files.write(Path.of(mc.gameDirectory.getPath(), "voxymap-selftest.txt"), report);
            stage = 6;
            mc.stop();
         }
      } catch (ReflectiveOperationException | IOException e) {
         log("model test FAIL " + e);
      }
   }

   /** Кто из кода карты создаёт элементы интерфейса (полные стеки основного потока 3 с, верхний кадр voxymap). */
   private static void sampleRenderThread(Minecraft mc) {
      Thread render = Thread.currentThread();
      Thread sampler = new Thread(() -> {
         java.util.Map<String, Integer> counts = new java.util.HashMap<>();
         int total = 0;
         for (int i = 0; i < 600; i++) {
            StackTraceElement[] st = render.getStackTrace();
            boolean gui = false;
            for (StackTraceElement e : st) {
               if (e.getClassName().contains("GuiRenderState")) {
                  gui = true;
               }

               if (gui && e.getClassName().startsWith("dev.aell.voxymapaddon")) {
                  counts.merge(e.getClassName().replace("dev.aell.voxymapaddon.client.", "") + "." + e.getMethodName() + ":" + e.getLineNumber(), 1, Integer::sum);
                  total++;
                  break;
               }
            }

            try {
               Thread.sleep(5);
            } catch (InterruptedException ex) {
               return;
            }
         }

         int all = total;
         counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(12)
            .forEach(e -> log("gui-sample " + e.getValue() + "/" + all + " " + e.getKey()));
      }, "VMTEST sampler");
      sampler.setDaemon(true);
      sampler.start();
   }

   private static boolean m2dReported;
   private static int m2dMarksBefore;

   private static void setField(Object o, String name, Object v) throws ReflectiveOperationException {
      Field f = o.getClass().getDeclaredField(name);
      f.setAccessible(true);
      f.set(o, v);
   }

   private static Object field(Object o, String name) throws ReflectiveOperationException {
      Field f = o.getClass().getDeclaredField(name);
      f.setAccessible(true);
      return f.get(o);
   }

   private static void m2dReport(dev.aell.voxymapaddon.client.map.Map2dEngine engine, String what) {
      if (!m2dReported && engine != null && engine.tiles().complete()) {
         m2dReported = true;
         log(String.format(java.util.Locale.ROOT, "%s complete after %.2fs (%s)", what, (System.nanoTime() - m2dOpenedAt) / 1.0E9, engine.stats()));
      }
   }

   private static void nextPhase() {
      m2dReported = false;
      m2dPhase++;
      m2dPhaseTick = 0;
   }

   private static void setInt(Object o, String name, int v) throws ReflectiveOperationException {
      Field f = o.getClass().getDeclaredField(name);
      f.setAccessible(true);
      f.setInt(o, v);
   }

   private static void clickAbs(Minecraft mc, double x, double y) {
      var screen = mc.gui.screen();
      if (screen != null) {
         screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(1, 0)), false);
         screen.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(1, 0)));
      }
   }

   private static void click(Minecraft mc, double fx, double fy) {
      if (mc.gui.screen() != null) {
         double x = mc.getWindow().getGuiScaledWidth() * fx;
         double y = mc.getWindow().getGuiScaledHeight() * fy;
         var screen = mc.gui.screen();
         screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(1, 0)), false);
         screen.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(1, 0)));
      }
   }

   private static void tick(Minecraft mc) {
      ticks++;
      switch (stage) {
         case 0 -> {
            if (ticks < 120) return;
            mc.gui.setScreen(null);
            LevelSettings settings = new LevelSettings(
               "vmtest", GameType.CREATIVE, new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT
            );
            mc.createWorldOpenFlows().createFreshLevel("vmtest", settings, new WorldOptions(20261012L, false, false), WorldPresets::createNormalWorldDimensions, null);
            log("create world");
            stage = 1;
            ticks = 0;
         }
         case 1 -> {
            if (mc.level == null || mc.player == null) return;
            if (ticks == 250) {
               mc.player.setDeltaMovement(0.2, 0.0, 0.1);
               Screenshot.grab(mc.gameDirectory, "vm_hud.png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
               log("hud shot");
            }
            if (ticks < 300) return;
            if (System.getProperty("voxymap.uiTest") != null) {
               stage = 5;
               ticks = 0;
               return;
            }

            MapScreen screen = new MapScreen();
            mc.gui.setScreen(screen);
            try {
               String c = System.getProperty("voxymap.center");
               if (c != null) {
                  String[] p = c.split(",");
                  set(screen, "viewCenterX", Double.parseDouble(p[0]));
                  set(screen, "viewCenterZ", Double.parseDouble(p[1]));
               }
               String bpp = System.getProperty("voxymap.bpp");
               if (bpp != null) set(screen, "blocksPerPixel", Double.parseDouble(bpp));
            } catch (ReflectiveOperationException e) {
               log("reflect FAIL " + e);
            }
            stage = 2;
            ticks = 0;
         }
         case 2 -> {
            if (shot < SHOT_AT.length && ticks >= SHOT_AT[shot]) {
               String name = "vm" + shot;
               Screenshot.grab(mc.gameDirectory, name + ".png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
               log("shot " + name + " ctrl=" + dev.aell.voxymapaddon.client.map.VoxyMapCameraController.isActive());
               shot++;
            }
            if (shot >= SHOT_AT.length && ticks > SHOT_AT[SHOT_AT.length - 1] + 40) {
               log("DONE");
               try {
                  Files.write(Path.of(mc.gameDirectory.getPath(), "voxymap-selftest.txt"), report);
               } catch (IOException ignored) {
               }
               stage = 3;
               mc.stop();
            }
         }
         case 5 -> uiTest(mc);
         default -> {
         }
      }
   }
}

