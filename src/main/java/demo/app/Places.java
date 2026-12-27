package demo.app;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Cities by name, the largest first when several have the same. From Overture's divisions, see MakePlaces. */
final class Places {

    /** @param own the name in the language of the place */
    record Place(String name, String own, String country, double lon, double lat, int people) {
    }

    private static final int KNOWN = 30_000; // people; smaller places have names that are words, such as Choir
    private static final Places ALL = new Places();

    private final List<Place> places = new ArrayList<>();
    private final Map<String, List<Place>> byName = new HashMap<>();

    private Places() {
        try (var in = Places.class.getResourceAsStream("/places.tsv")) {
            if (in == null) {
                return;
            }
            var lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                String[] part = line.split("\t", -1);
                var place = new Place(part[0], part[1], part[2], Double.parseDouble(part[3]), Double.parseDouble(part[4]), Integer.parseInt(part[5]));
                places.add(place);
                for (String name : new String[] {plain(place.name), plain(place.own)}) {
                    var same = byName.computeIfAbsent(name, n -> new ArrayList<>());
                    if (!same.contains(place)) {
                        same.add(place);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Without accents and capitals. */
    static String plain(String name) {
        return Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }

    /** What begins with these letters, large cities first. */
    static List<Place> like(String start, int most) {
        String plain = plain(start);
        if (plain.isEmpty()) {
            return List.of();
        }
        var found = new ArrayList<>(ALL.byName.getOrDefault(plain, List.of()));
        for (var place : ALL.places) { // they are sorted by size
            if (found.size() >= most) {
                break;
            }
            if (!found.contains(place) && (plain(place.name).startsWith(plain) || plain(place.own).startsWith(plain))) {
                found.add(place);
            }
        }
        return found.subList(0, Math.min(most, found.size()));
    }

    /** All with a name, the largest first. */
    static List<Place> all(String name) {
        return ALL.byName.getOrDefault(plain(name), List.of()).stream().sorted(Comparator.comparingInt(Place::people).reversed()).toList();
    }

    /** The largest place with a name, or null. */
    static Place named(String name) {
        return ALL.byName.getOrDefault(plain(name), List.of()).stream().max(Comparator.comparingInt(Place::people)).orElse(null);
    }

    /** The place whose name is in a sentence: the longest name, then the largest place. */
    static Place in(String sentence) {
        String[] words = plain(sentence).split(" ");
        for (int length = Math.min(words.length, 5); length > 0; length--) {
            Place best = null;
            for (int i = 0; i + length <= words.length; i++) {
                var place = named(String.join(" ", List.of(words).subList(i, i + length)));
                if (place != null && place.people >= KNOWN && (best == null || place.people > best.people)) {
                    best = place;
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }
}
