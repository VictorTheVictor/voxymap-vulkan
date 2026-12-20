/*
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/.
 *
 * Java port of name-engine by TadaTeruki (https://github.com/TadaTeruki/name-engine, src/lib.rs at 935856a),
 * with the place-name evaluation of its examples/us_evaluated.rs.
 */
package dev.aell.voxymapaddon.client.objects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.DoubleSupplier;

/**
 * Markov chain over syllables: a name is cut into syllables, each with its pronunciation, and a new name chains
 * syllables of different real names whose sounds join the way they do in the data (the last sound of one syllable
 * and the first of the next).
 */
final class NameEngine {
   /** One syllable: spelling and pronunciation. */
   record Syllable(String letters, String phonics) {
   }

   record Name(List<Syllable> syllables) {
      String content() {
         StringBuilder out = new StringBuilder();
         for (Syllable s : this.syllables) {
            out.append(s.letters());
         }
         return out.toString();
      }

      char lastChar(int i) {
         String p = this.syllables.get(i).phonics();
         return p.charAt(p.length() - 1);
      }
   }

   /** Which syllable of which name. */
   record Pick(int name, int syllable) {
   }

   record Generated(String name, List<Pick> syllables) {
   }

   private record Outgoing(int name, int syllable, boolean toRestore) {
   }

   private final List<Name> names;
   private final List<Pick> incoming = new ArrayList<>();
   private final List<Outgoing> outgoing = new ArrayList<>();
   private final Map<Character, List<Integer>> outgoingTree = new HashMap<>();
   /** Per last sound: cumulative probability -> first sound of the next syllable. */
   private final Map<Character, TreeMap<Double, Character>> connection = new HashMap<>();

   NameEngine(List<Name> names) {
      this.names = List.copyOf(names);
      Map<Character, Map<Character, Integer>> counts = new HashMap<>();
      for (int n = 0; n < this.names.size(); n++) {
         Name name = this.names.get(n);
         int count = name.syllables().size();
         for (int c = 0; c + 1 < count; c++) {
            char in = name.lastChar(c);
            char out = name.syllables().get(c + 1).phonics().charAt(0);
            counts.computeIfAbsent(in, k -> new HashMap<>()).merge(out, 1, Integer::sum);
            if (c == 0) {
               this.incoming.add(new Pick(n, c));
            }
            this.outgoing.add(new Outgoing(n, c + 1, c + 1 != count - 1));
            this.outgoingTree.computeIfAbsent(out, k -> new ArrayList<>()).add(this.outgoing.size() - 1);
         }
      }
      counts.forEach((in, outs) -> {
         int sum = outs.values().stream().mapToInt(Integer::intValue).sum();
         TreeMap<Double, Character> cumulative = new TreeMap<>();
         double p = 0.0;
         for (Map.Entry<Character, Integer> e : new TreeMap<>(outs).entrySet()) {
            p += (double)e.getValue() / sum;
            cumulative.put(p, e.getKey());
         }
         this.connection.put(in, cumulative);
      });
   }

   List<Name> names() {
      return this.names;
   }

   /** One name; {@code random} gives numbers in [0, 1). */
   Generated generate(DoubleSupplier random) {
      List<Pick> picks = new ArrayList<>();
      picks.add(this.incoming.get((int)(random.getAsDouble() * this.incoming.size())));
      boolean more = true;
      // guard: the data always ends a chain, but never loop forever on odd input
      for (int guard = 0; more && guard < 16; guard++) {
         Pick last = picks.get(picks.size() - 1);
         TreeMap<Double, Character> next = this.connection.get(this.names.get(last.name()).lastChar(last.syllable()));
         if (next == null) {
            break;
         }
         Map.Entry<Double, Character> sound = next.ceilingEntry(random.getAsDouble());
         if (sound == null) {
            sound = next.lastEntry();
         }
         List<Integer> candidates = this.outgoingTree.get(sound.getValue());
         Outgoing chosen = this.outgoing.get(candidates.get((int)(random.getAsDouble() * candidates.size())));
         picks.add(new Pick(chosen.name(), chosen.syllable()));
         more = chosen.toRestore();
      }
      StringBuilder out = new StringBuilder();
      for (Pick pick : picks) {
         out.append(this.syllable(pick).letters());
      }
      return new Generated(out.toString(), picks);
   }

   Syllable syllable(Pick pick) {
      return this.names.get(pick.name()).syllables().get(pick.syllable());
   }

   /**
    * Reads the CSV of the name-engine examples: {@code Name,pronunciation,Syl_phon:syl_phon...}, one name a line.
    */
   static NameEngine fromCsv(String csv) {
      List<Name> names = new ArrayList<>();
      for (String line : csv.split("\r?\n")) {
         int comma = line.lastIndexOf(',');
         if (line.isBlank() || comma < 0) {
            continue;
         }
         List<Syllable> syllables = new ArrayList<>();
         boolean ok = true;
         for (String phrase : line.substring(comma + 1).split(":")) {
            int split = phrase.indexOf('_');
            if (split < 0 || split + 1 >= phrase.length()) {
               ok = false;
               break;
            }
            syllables.add(new Syllable(phrase.substring(0, split), phrase.substring(split + 1)));
         }
         if (ok && !syllables.isEmpty()) {
            names.add(new Name(syllables));
         }
      }
      return new NameEngine(names);
   }

   /** Score of a generated place name, or -1 to throw it away (examples/us_evaluated.rs). */
   double evaluate(Generated generated) {
      List<Pick> picks = generated.syllables();
      // just the real name the first syllable came from
      if (this.names.get(picks.get(0).name()).content().equals(generated.name())) {
         return -1.0;
      }
      // the same syllable twice in a row, like 'Woodwood'
      for (int i = 1; i < picks.size(); i++) {
         if (this.syllable(picks.get(i)).letters().equalsIgnoreCase(this.syllable(picks.get(i - 1)).letters())) {
            return -1.0;
         }
      }
      // '+' separates words
      List<Integer> words = new ArrayList<>();
      words.add(0);
      for (Pick pick : picks) {
         if (this.syllable(pick).letters().equals("+")) {
            words.add(0);
         } else {
            words.set(words.size() - 1, words.get(words.size() - 1) + 1);
         }
      }
      int longest = words.stream().mapToInt(Integer::intValue).max().orElse(0);
      return normal(longest, 2.25, 2.0) * normal(words.size(), 1.5, 1.0);
   }

   private static double normal(double x, double mean, double deviation) {
      double a = 1.0 / (deviation * Math.sqrt(2.0 * Math.PI));
      double b = -((x - mean) * (x - mean)) / (2.0 * deviation * deviation);
      return a * Math.exp(b);
   }

   /** Final spelling: '+' is a space, '*' marks word edges. */
   static String format(String raw) {
      return raw.replace('+', ' ').replace("*", "");
   }
}
