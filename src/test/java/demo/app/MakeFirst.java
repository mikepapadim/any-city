package demo.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/** Reads the city that is part of the demo, and writes it as first.parquet. Run by hand. */
final class MakeFirst {

    public static void main(String[] args) throws Exception {
        var all = new ArrayList<Building>();
        new Overture().read(-73.985, 40.750, all::addAll);
        var file = Path.of("src/main/resources/first.parquet");
        Store.write(file, all);
        var again = Store.read(dev.hardwood.InputFile.of(file));
        System.out.printf("%d buildings, %d again, %.2f MB%n", all.size(), again.size(), Files.size(file) / 1e6);
        System.exit(0);
    }
}
