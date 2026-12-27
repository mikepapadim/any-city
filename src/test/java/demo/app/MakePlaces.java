package demo.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;

import dev.hardwood.reader.FilterPredicate;
import dev.hardwood.reader.ParquetFileReader;
import dev.hardwood.schema.ColumnProjection;

/** Makes places.tsv from Overture's divisions, with Hardwood: {@code MakePlaces <address of the Parquet file>}. Run by hand, once. */
final class MakePlaces {

    public static void main(String[] args) throws Exception {
        var bytes = new LongAdder();
        var places = new ArrayList<Places.Place>();
        try (var file = ParquetFileReader.open(new Remote(args[0], bytes));
             var rows = file.buildRowReader().projection(ColumnProjection.columns("names", "country", "population", "subtype", "class", "bbox")).filter(FilterPredicate.or(FilterPredicate.gtEq("population", 40_000), FilterPredicate.eq("class", "city"))).build()) {
            while (rows.hasNext()) {
                rows.next();
                String kind = rows.getString("subtype");
                if (!"locality".equals(kind) || rows.isNull("names")) {
                    continue;
                }
                var names = rows.getStruct("names");
                String own = names.getString("primary");
                String english = own;
                if (!names.isNull("common")) {
                    for (var entry : names.getMap("common").getEntries()) {
                        if ("en".equals(entry.getStringKey())) {
                            english = entry.getStringValue();
                        }
                    }
                }
                var box = rows.getStruct("bbox");
                places.add(new Places.Place(clean(english), clean(own), rows.isNull("country") ? "" : rows.getString("country"),
                        (box.getDouble("xmin") + box.getDouble("xmax")) / 2, (box.getDouble("ymin") + box.getDouble("ymax")) / 2, rows.isNull("population") ? 0 : rows.getInt("population"))); // some cities have none, Porto is one
            }
        }
        places.sort(Comparator.comparingInt(Places.Place::people).reversed());
        var seen = new HashSet<String>();
        var lines = new ArrayList<String>();
        for (var p : places) {
            if (seen.add(p.name() + p.country() + Math.round(p.lon()) + Math.round(p.lat()))) {
                lines.add(String.format(Locale.ROOT, "%s\t%s\t%s\t%.4f\t%.4f\t%d", p.name(), p.own(), p.country(), p.lon(), p.lat(), p.people()));
            }
        }
        Files.write(Path.of("src/main/resources/places.tsv"), lines);
        System.out.printf("%d places from %.1f MB%n", lines.size(), bytes.sum() / 1e6);
        System.exit(0);
    }

    private static String clean(String name) {
        return name.replaceAll("\\s+", " ").strip();
    }
}
