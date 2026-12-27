package demo.app;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/** Reads cities into the cache, and says how many heights are mapped: {@code Fetch name[,country] ...} */
final class Fetch {

    public static void main(String[] args) throws Exception {
        var overture = new Overture();
        String release = overture.release().name();
        try (var threads = Executors.newFixedThreadPool(6)) {
            for (String name : args) {
                threads.submit(() -> {
                    try {
                        var place = place(name);
                        var file = Store.file(release, place.lon(), place.lat());
                        List<Building> all = new ArrayList<>();
                        if (Files.exists(file)) {
                            all = Store.read(dev.hardwood.InputFile.of(file));
                        } else {
                            overture.read(place.lon(), place.lat(), all::addAll);
                            Store.write(file, all);
                        }
                        var whole = all.stream().filter(b -> b.role() != Building.PART).toList();
                        System.out.printf("%-16s %6d buildings, height %5.1f %%, floors only %5.1f %%, both %5d%n", name, whole.size(),
                                100.0 * whole.stream().filter(b -> b.height() > 0).count() / whole.size(), 100.0 * whole.stream().filter(b -> !(b.height() > 0) && b.floors() > 0).count() / whole.size(),
                                whole.stream().filter(b -> b.height() > 0 && b.floors() > 0).count());
                    } catch (Throwable e) {
                        System.out.println(name + ": " + e);
                    }
                });
            }
        }
        System.exit(0);
    }

    static Places.Place place(String name) {
        String[] part = name.split(",");
        return Places.like(part[0], 50).stream().filter(p -> part.length == 1 || p.country().equals(part[1])).findFirst().orElseThrow();
    }
}
