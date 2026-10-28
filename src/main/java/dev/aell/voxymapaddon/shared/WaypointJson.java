package dev.aell.voxymapaddon.shared;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class WaypointJson {
   private static final int DEFAULT_COLOR = -10295297;
   private static final int MAX_NESTING_DEPTH = 32;

   private WaypointJson() {
   }

   public static String writeList(List<WaypointDto> waypoints) {
      StringBuilder sb = new StringBuilder();
      sb.append("{\"waypoints\":[");

      for (int i = 0; i < waypoints.size(); i++) {
         if (i > 0) {
            sb.append(',');
         }

         writeObject(sb, waypoints.get(i));
      }

      sb.append("]}");
      return sb.toString();
   }

   public static String writeOne(WaypointDto waypoint) {
      StringBuilder sb = new StringBuilder();
      writeObject(sb, waypoint);
      return sb.toString();
   }

   public static List<WaypointDto> readList(String json) {
      try {
         if (new WaypointJson.Parser(json).parseValue() instanceof Map<?, ?> map && map.get("waypoints") instanceof List<?> list) {
            List<WaypointDto> result = new ArrayList<>();

            for (Object element : list) {
               WaypointDto waypoint = toWaypoint(element, null);
               if (waypoint != null) {
                  result.add(waypoint);
               }
            }

            return result;
         } else {
            return List.of();
         }
      } catch (RuntimeException var8) {
         return List.of();
      }
   }

   public static WaypointDto readOne(String json, String fallbackId) {
      try {
         return toWaypoint(new WaypointJson.Parser(json).parseValue(), fallbackId);
      } catch (RuntimeException var3) {
         return null;
      }
   }

   private static WaypointDto toWaypoint(Object element, String fallbackId) {
      if (!(element instanceof Map<?, ?> map)) {
         return null;
      } else {
         String id = asString(map.get("id"));
         if (id == null || id.isBlank()) {
            id = fallbackId;
         }

         String name = asString(map.get("name"));
         Double x = asDouble(map.get("x"));
         Double y = asDouble(map.get("y"));
         Double z = asDouble(map.get("z"));
         return id != null && !id.isBlank() && name != null && !name.isBlank() && x != null && y != null && z != null
            ? new WaypointDto(id, name, x, y, z, parseColor(asString(map.get("color"))))
            : null;
      }
   }

   private static void writeObject(StringBuilder sb, WaypointDto waypoint) {
      sb.append('{');
      writeStringField(sb, "id", waypoint.id());
      sb.append(',');
      writeStringField(sb, "name", waypoint.name());
      sb.append(',');
      writeNumberField(sb, "x", waypoint.x());
      sb.append(',');
      writeNumberField(sb, "y", waypoint.y());
      sb.append(',');
      writeNumberField(sb, "z", waypoint.z());
      sb.append(',');
      writeStringField(sb, "color", Integer.toHexString(waypoint.color()));
      sb.append('}');
   }

   private static void writeStringField(StringBuilder sb, String key, String value) {
      sb.append('"').append(key).append("\":");
      writeString(sb, value);
   }

   private static void writeNumberField(StringBuilder sb, String key, double value) {
      sb.append('"').append(key).append("\":").append(formatNumber(value));
   }

   private static String formatNumber(double value) {
      return Double.isFinite(value) && value == Math.rint(value) && Math.abs(value) < 1.0E15 ? Long.toString((long)value) : Double.toString(value);
   }

   private static void writeString(StringBuilder sb, String value) {
      sb.append('"');
      if (value != null) {
         for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
               case '\t':
                  sb.append("\\t");
                  break;
               case '\n':
                  sb.append("\\n");
                  break;
               case '\r':
                  sb.append("\\r");
                  break;
               case '"':
                  sb.append("\\\"");
                  break;
               case '\\':
                  sb.append("\\\\");
                  break;
               default:
                  if (c < ' ') {
                     sb.append(String.format(Locale.ROOT, "\\u%04x", Integer.valueOf(c)));
                  } else {
                     sb.append(c);
                  }
            }
         }
      }

      sb.append('"');
   }

   private static int parseColor(String value) {
      if (value != null) {
         try {
            return (int)Long.parseLong(value, 16);
         } catch (NumberFormatException var2) {
         }
      }

      return -10295297;
   }

   private static String asString(Object value) {
      return value instanceof String s ? s : null;
   }

   private static Double asDouble(Object value) {
      if (value instanceof Number n) {
         double d = n.doubleValue();
         return Double.isFinite(d) ? d : null;
      } else {
         return null;
      }
   }

   private static final class Parser {
      private final String text;
      private int pos;
      private int depth;

      Parser(String text) {
         this.text = text;
      }

      Object parseValue() {
         char c = this.peek();
         if ((c == '{' || c == '[') && this.depth >= 32) {
            throw new IllegalArgumentException("JSON nested too deeply at " + this.pos);
         } else {
            return switch (c) {
               case '"' -> this.parseString();
               case '[' -> this.parseArray();
               case 'f' -> this.parseLiteral("false", Boolean.FALSE);
               case 'n' -> this.parseLiteral("null", null);
               case 't' -> this.parseLiteral("true", Boolean.TRUE);
               case '{' -> this.parseObject();
               default -> this.parseNumber();
            };
         }
      }

      private Map<String, Object> parseObject() {
         this.expect('{');
         this.depth++;
         Map<String, Object> result = new LinkedHashMap<>();
         if (this.peek() == '}') {
            this.pos++;
            this.depth--;
            return result;
         } else {
            char next;
            do {
               this.skipWhitespace();
               String key = this.parseString();
               this.expect(':');
               result.put(key, this.parseValue());
               next = this.peek();
               this.pos++;
               if (next == '}') {
                  this.depth--;
                  return result;
               }
            } while (next == ',');

            throw new IllegalArgumentException("Expected ',' or '}' at " + this.pos);
         }
      }

      private List<Object> parseArray() {
         this.expect('[');
         this.depth++;
         List<Object> result = new ArrayList<>();
         if (this.peek() == ']') {
            this.pos++;
            this.depth--;
            return result;
         } else {
            char next;
            do {
               result.add(this.parseValue());
               next = this.peek();
               this.pos++;
               if (next == ']') {
                  this.depth--;
                  return result;
               }
            } while (next == ',');

            throw new IllegalArgumentException("Expected ',' or ']' at " + this.pos);
         }
      }

      private String parseString() {
         this.expect('"');
         StringBuilder sb = new StringBuilder();

         while (this.pos < this.text.length()) {
            char c = this.text.charAt(this.pos++);
            if (c == '"') {
               return sb.toString();
            }

            if (c != '\\') {
               sb.append(c);
            } else {
               if (this.pos >= this.text.length()) {
                  throw new IllegalArgumentException("Unterminated escape");
               }

               char escape = this.text.charAt(this.pos++);
               switch (escape) {
                  case '"':
                     sb.append('"');
                     break;
                  case '/':
                     sb.append('/');
                     break;
                  case '\\':
                     sb.append('\\');
                     break;
                  case 'b':
                     sb.append('\b');
                     break;
                  case 'f':
                     sb.append('\f');
                     break;
                  case 'n':
                     sb.append('\n');
                     break;
                  case 'r':
                     sb.append('\r');
                     break;
                  case 't':
                     sb.append('\t');
                     break;
                  case 'u':
                     if (this.pos + 4 > this.text.length()) {
                        throw new IllegalArgumentException("Bad unicode escape");
                     }

                     sb.append((char)Integer.parseInt(this.text.substring(this.pos, this.pos + 4), 16));
                     this.pos += 4;
                     break;
                  default:
                     throw new IllegalArgumentException("Unknown escape \\" + escape);
               }
            }
         }

         throw new IllegalArgumentException("Unterminated string");
      }

      private Double parseNumber() {
         int start = this.pos;
         if (this.pos < this.text.length() && this.text.charAt(this.pos) == '-') {
            this.pos++;
         }

         while (this.pos < this.text.length() && Character.isDigit(this.text.charAt(this.pos))) {
            this.pos++;
         }

         if (this.pos < this.text.length() && this.text.charAt(this.pos) == '.') {
            this.pos++;

            while (this.pos < this.text.length() && Character.isDigit(this.text.charAt(this.pos))) {
               this.pos++;
            }
         }

         if (this.pos < this.text.length() && (this.text.charAt(this.pos) == 'e' || this.text.charAt(this.pos) == 'E')) {
            this.pos++;
            if (this.pos < this.text.length() && (this.text.charAt(this.pos) == '+' || this.text.charAt(this.pos) == '-')) {
               this.pos++;
            }

            while (this.pos < this.text.length() && Character.isDigit(this.text.charAt(this.pos))) {
               this.pos++;
            }
         }

         if (this.pos == start) {
            throw new IllegalArgumentException("Invalid number at " + this.pos);
         } else {
            return Double.parseDouble(this.text.substring(start, this.pos));
         }
      }

      private Object parseLiteral(String literal, Object value) {
         if (this.pos + literal.length() <= this.text.length() && this.text.regionMatches(this.pos, literal, 0, literal.length())) {
            this.pos = this.pos + literal.length();
            return value;
         } else {
            throw new IllegalArgumentException("Invalid literal at " + this.pos);
         }
      }

      private void expect(char c) {
         this.skipWhitespace();
         if (this.pos < this.text.length() && this.text.charAt(this.pos) == c) {
            this.pos++;
         } else {
            throw new IllegalArgumentException("Expected '" + c + "' at " + this.pos);
         }
      }

      private char peek() {
         this.skipWhitespace();
         if (this.pos >= this.text.length()) {
            throw new IllegalArgumentException("Unexpected end of JSON");
         } else {
            return this.text.charAt(this.pos);
         }
      }

      private void skipWhitespace() {
         while (this.pos < this.text.length() && Character.isWhitespace(this.text.charAt(this.pos))) {
            this.pos++;
         }
      }
   }
}
