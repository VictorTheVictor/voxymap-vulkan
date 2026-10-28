package dev.aell.voxymapaddon.client.map;

import dev.aell.voxymapaddon.client.VoxyMapClient;
import dev.aell.voxymapaddon.shared.WaypointDto;
import dev.aell.voxymapaddon.shared.WaypointJson;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

final class WaypointSyncClient {
   private static final Duration REFRESH_INTERVAL = Duration.ofSeconds(4L);
   private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5L);
   private static final String PASSWORD_HEADER = "X-VoxyMap-Password";
   private static final HttpClient HTTP = HttpClient.newBuilder()
      .version(Version.HTTP_1_1)
      .connectTimeout(REQUEST_TIMEOUT)
      .executor(Executors.newFixedThreadPool(2, runnable -> {
         Thread thread = new Thread(runnable, "VoxyMap-WaypointSync");
         thread.setDaemon(true);
         return thread;
      }))
      .build();
   private static final ConcurrentHashMap<String, WaypointSyncClient.State> STATES = new ConcurrentHashMap<>();

   private WaypointSyncClient() {
   }

   static List<WaypointManager.Waypoint> cached(String worldId, String address) {
      WaypointSyncClient.State state = stateFor(worldId, address);
      maybeRefresh(worldId, address, state);
      return state.cached;
   }

   static WaypointSyncClient.Status status(String worldId, String address) {
      return stateFor(worldId, address).status;
   }

   static String lastError(String worldId, String address) {
      return stateFor(worldId, address).lastError;
   }

   static void add(String worldId, String address, String password, WaypointManager.Waypoint waypoint) {
      WaypointSyncClient.State state = stateFor(worldId, address);
      List<WaypointManager.Waypoint> updated = new ArrayList<>(state.cached);
      updated.removeIf(w -> w.id().equals(waypoint.id()));
      updated.add(waypoint);
      state.cached = List.copyOf(updated);
      state.mutations.incrementAndGet();
      mutate(worldId, address, "PUT", BodyPublishers.ofString(WaypointJson.writeOne(toDto(waypoint)), StandardCharsets.UTF_8), waypoint.id(), password);
   }

   static void remove(String worldId, String address, String password, String id) {
      WaypointSyncClient.State state = stateFor(worldId, address);
      List<WaypointManager.Waypoint> updated = new ArrayList<>(state.cached);
      updated.removeIf(w -> w.id().equals(id));
      state.cached = List.copyOf(updated);
      state.mutations.incrementAndGet();
      mutate(worldId, address, "DELETE", BodyPublishers.noBody(), id, password);
   }

   private static WaypointSyncClient.State stateFor(String worldId, String address) {
      return STATES.computeIfAbsent(worldId + "\u0000" + address, key -> new WaypointSyncClient.State());
   }

   private static void maybeRefresh(String worldId, String address, WaypointSyncClient.State state) {
      long now = System.nanoTime();
      if (!state.inFlight && now - state.lastFetchStartNanos >= REFRESH_INTERVAL.toNanos()) {
         state.inFlight = true;
         state.lastFetchStartNanos = now;
         long mutationsAtStart = state.mutations.get();
         String url = normalize(address) + "/waypoints/" + worldId;

         HttpRequest request;
         try {
            request = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET().build();
         } catch (RuntimeException var10) {
            state.inFlight = false;
            state.status = WaypointSyncClient.Status.ERROR;
            state.lastError = "Bad address: " + var10.getMessage();
            VoxyMapClient.LOGGER.warn("[VoxyMap] Waypoint sync address for {} is invalid ({}): {}", new Object[]{worldId, address, var10.toString()});
            return;
         }

         HTTP.sendAsync(request, BodyHandlers.ofString(StandardCharsets.UTF_8))
            .orTimeout(REQUEST_TIMEOUT.toSeconds() + 1L, TimeUnit.SECONDS)
            .whenComplete((response, error) -> {
               state.inFlight = false;
               if (error != null) {
                  state.status = WaypointSyncClient.Status.ERROR;
                  state.lastError = rootCause(error).toString();
                  VoxyMapClient.LOGGER.warn("[VoxyMap] Waypoint sync GET {} failed: {}", url, state.lastError);
               } else if (response.statusCode() != 200) {
                  state.status = WaypointSyncClient.Status.ERROR;
                  state.lastError = "HTTP " + response.statusCode();
                  VoxyMapClient.LOGGER.warn("[VoxyMap] Waypoint sync GET {} returned {}", url, response.statusCode());
               } else if (state.mutations.get() != mutationsAtStart) {
                  state.lastFetchStartNanos = Long.MIN_VALUE;
               } else {
                  state.cached = fromDtos(WaypointJson.readList(response.body()));
                  state.status = WaypointSyncClient.Status.OK;
                  state.lastError = null;
               }
            });
      }
   }

   private static Throwable rootCause(Throwable error) {
      Throwable cause = error;

      while (cause.getCause() != null && cause.getCause() != cause) {
         cause = cause.getCause();
      }

      return cause;
   }

   private static void mutate(String worldId, String address, String method, BodyPublisher body, String id, String password) {
      WaypointSyncClient.State state = stateFor(worldId, address);

      HttpRequest request;
      try {
         request = HttpRequest.newBuilder(URI.create(normalize(address) + "/waypoints/" + worldId + "/" + id))
            .timeout(REQUEST_TIMEOUT)
            .header("X-VoxyMap-Password", password == null ? "" : password)
            .method(method, body)
            .build();
      } catch (RuntimeException var9) {
         state.status = WaypointSyncClient.Status.ERROR;
         state.lastError = "Bad address or password: " + var9.getMessage();
         VoxyMapClient.LOGGER.warn("[VoxyMap] Waypoint sync {} for {} could not be sent: {}", new Object[]{method, worldId, var9.toString()});
         return;
      }

      HTTP.sendAsync(request, BodyHandlers.discarding()).orTimeout(REQUEST_TIMEOUT.toSeconds() + 1L, TimeUnit.SECONDS).whenComplete((response, error) -> {
         if (error != null) {
            state.lastError = rootCause(error).toString();
            VoxyMapClient.LOGGER.warn("[VoxyMap] Waypoint sync {} failed for {}: {}", new Object[]{method, worldId, state.lastError});
            state.status = WaypointSyncClient.Status.ERROR;
         } else if (response.statusCode() >= 400) {
            state.lastError = "HTTP " + response.statusCode();
            VoxyMapClient.LOGGER.warn("[VoxyMap] Waypoint sync {} rejected for {}: HTTP {}", new Object[]{method, worldId, response.statusCode()});
            state.status = WaypointSyncClient.Status.ERROR;
         }

         state.mutations.incrementAndGet();
         state.lastFetchStartNanos = Long.MIN_VALUE;
      });
   }

   private static String normalize(String address) {
      String trimmed = address.trim();

      while (trimmed.endsWith("/")) {
         trimmed = trimmed.substring(0, trimmed.length() - 1);
      }

      if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
         trimmed = "http://" + trimmed;
      }

      return trimmed;
   }

   private static List<WaypointManager.Waypoint> fromDtos(List<WaypointDto> dtos) {
      List<WaypointManager.Waypoint> result = new ArrayList<>(dtos.size());

      for (WaypointDto dto : dtos) {
         result.add(new WaypointManager.Waypoint(dto.id(), dto.name(), dto.x(), dto.y(), dto.z(), dto.color(), true));
      }

      return List.copyOf(result);
   }

   private static WaypointDto toDto(WaypointManager.Waypoint waypoint) {
      return new WaypointDto(waypoint.id(), waypoint.name(), waypoint.x(), waypoint.y(), waypoint.z(), waypoint.color());
   }

   private static final class State {
      volatile List<WaypointManager.Waypoint> cached = List.of();
      volatile long lastFetchStartNanos = Long.MIN_VALUE;
      volatile boolean inFlight = false;
      volatile WaypointSyncClient.Status status = WaypointSyncClient.Status.SYNCING;
      volatile String lastError = null;
      final AtomicLong mutations = new AtomicLong();
   }

   static enum Status {
      SYNCING,
      OK,
      ERROR;
   }
}
