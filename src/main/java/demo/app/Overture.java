package demo.app;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import dev.hardwood.HardwoodContext;
import dev.hardwood.Validity;
import dev.hardwood.metadata.ColumnMetaData;
import dev.hardwood.metadata.RowGroup;
import dev.hardwood.reader.ColumnReader;
import dev.hardwood.reader.FilterPredicate;
import dev.hardwood.reader.ParquetFileReader;
import dev.hardwood.reader.RowGroupPredicate;
import dev.hardwood.schema.ColumnProjection;

/** The buildings of the world, from Overture Maps: Parquet files on a public server, of which Hardwood reads the few parts that a city needs. */
final class Overture {

    static final float HALF = 2600; // metres from the middle to each side
    private static final String INDEX = "https://stac.overturemaps.org/";
    private static final String STORE = "https://overturemaps-us-west-2.s3.us-west-2.amazonaws.com/";
    private static final Pattern FILE = Pattern.compile("<Key>([^<]+)</Key>.*?<Size>(\\d+)</Size>");

    /** @param box west, south, east, north */
    record Part(String address, double[] box) {
    }

    /** @param bytes of all files together */
    record Release(String name, List<Part> parts, long bytes) {
    }

    /** @param broken shapes that could not be read */
    record Tally(int files, int buildings, int broken, long bytes) {
    }

    final LongAdder arrived = new LongAdder();
    private final HardwoodContext hardwood = HardwoodContext.create();
    private Release release;

    /** Which files there are now, and which part of the world is in which. Old releases disappear, so it asks at each start. */
    synchronized Release release() throws IOException {
        if (release == null) {
            var json = new ObjectMapper();
            String name = json.readTree(text(INDEX + "catalog.json")).path("latest").asText();
            if (!name.matches("[0-9.-]+")) {
                throw new IOException("Overture names no latest release");
            }
            var listing = new FutureTask<>(() -> text(STORE + "?list-type=2&prefix=release/" + name + "/theme=buildings/type=building/"));
            Thread.ofVirtual().start(listing);
            JsonNode boxes = json.readTree(text(INDEX + name + "/buildings/building/collection.json")).path("extent").path("spatial").path("bbox");
            var files = FILE.matcher(result(listing));
            var parts = new ArrayList<Part>();
            long bytes = 0;
            while (files.find()) {
                var box = boxes.path(parts.size() + 1); // the first is that of all together
                parts.add(new Part(STORE + files.group(1), new double[] {box.path(0).asDouble(), box.path(1).asDouble(), box.path(2).asDouble(), box.path(3).asDouble()}));
                bytes += Long.parseLong(files.group(2));
            }
            if (parts.isEmpty() || parts.size() != boxes.size() - 1) {
                throw new IOException("Overture's index names " + (boxes.size() - 1) + " files, and there are " + parts.size());
            }
            release = new Release(name, parts, bytes);
        }
        return release;
    }

    private static String result(FutureTask<String> task) throws IOException {
        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped", e);
        } catch (ExecutionException e) {
            throw new IOException(e.getCause().getMessage(), e.getCause());
        }
    }

    private String text(String address) throws IOException {
        try {
            var answer = Remote.CLIENT.send(HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofString());
            arrived.add(answer.body().length());
            if (answer.statusCode() != 200) {
                throw new IOException(address + " answers " + answer.statusCode());
            }
            return answer.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped", e);
        }
    }

    // tag::read[]
    /** Reads the buildings around a place, and hands them on as they arrive, one batch at a time. */
    Tally read(double lon, double lat, Consumer<List<Building>> arrivals) throws IOException {
        long before = arrived.sum();
        double up = Math.toDegrees(HALF / 6_371_008.8);
        double aside = up / Math.cos(Math.toRadians(lat));
        double[] here = {lon - aside, lat - up, lon + aside, lat + up};
        var files = release().parts().stream().filter(part -> meet(part.box(), here)).toList();
        int[] count = new int[2];
        for (Part part : files) {
            try (var file = ParquetFileReader.open(new Remote(part.address(), arrived), hardwood)) {
                var jobs = new ArrayList<Callable<Void>>();
                for (RowGroup group : file.getFileMetaData().rowGroups()) {
                    if (meet(box(group), here)) {
                        jobs.add(() -> {
                            read(file, group, here, new Shapes(lon, lat), arrivals, count);
                            return null;
                        });
                    }
                }
                together(jobs);
            }
        }
        return new Tally(files.size(), count[0], count[1], arrived.sum() - before);
    }

    private static void read(ParquetFileReader file, RowGroup group, double[] here, Shapes shapes, Consumer<List<Building>> arrivals, int[] tally) throws IOException {
        long start = group.columns().stream().mapToLong(column -> start(column.metaData())).min().orElseThrow();
        long size = group.columns().stream().mapToLong(column -> column.metaData().totalCompressedSize()).sum();
        try (var reader = file.buildColumnReaders(ColumnProjection.columns("geometry", "height", "min_height", "num_floors", "subtype", "class"))
                .filter(RowGroupPredicate.byteRange(start, start + size))
                .filter(FilterPredicate.and(
                        FilterPredicate.gt("bbox.xmax", here[0]), FilterPredicate.gt("bbox.ymax", here[1]),
                        FilterPredicate.lt("bbox.xmin", here[2]), FilterPredicate.lt("bbox.ymin", here[3])))
                .build()) {
            while (reader.nextBatch()) {
                int count = reader.getRecordCount();
                var outlines = reader.getColumnReader("geometry").getBinaryValues();
                var height = reader.getColumnReader("height");
                var base = reader.getColumnReader("min_height");
                var floors = reader.getColumnReader("num_floors");
                String[] kind = reader.getColumnReader("subtype").getStrings();
                String[] use = reader.getColumnReader("class").getStrings();
                var batch = new ArrayList<Building>(count);
                for (int i = 0; i < count; i++) {
                    float[] walls = shapes.walls(outlines.buffer(i), outlines.start(i), outlines.end(i));
                    if (walls != null) {
                        batch.add(new Building(walls, real(height, i, Float.NaN), real(base, i, 0), whole(floors, i), kind[i], use[i]));
                    }
                }
                synchronized (tally) {
                    tally[0] += batch.size();
                    tally[1] += count - batch.size();
                    arrivals.accept(batch);
                }
            }
        }
    }
    // end::read[]

    private static void together(List<Callable<Void>> jobs) throws IOException {
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var result : threads.invokeAll(jobs)) {
                result.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped", e);
        } catch (ExecutionException e) {
            throw new IOException(e.getCause().getMessage(), e.getCause());
        }
    }

    private static boolean meet(double[] a, double[] b) {
        return a[0] <= b[2] && a[2] >= b[0] && a[1] <= b[3] && a[3] >= b[1];
    }

    /**
     * Where a row group lies, from its statistics. The filter alone would read far more: Hardwood sorts NaN above all numbers, and these files do
     * not say that they have none, so it cannot leave out a row group because of a "greater than".
     */
    private static double[] box(RowGroup group) {
        double[] box = {-180, -90, 180, 90};
        for (var column : group.columns()) {
            var data = column.metaData();
            var known = data.statistics();
            if (known == null || known.minValue() == null || known.maxValue() == null) {
                continue;
            }
            switch (data.pathInSchema().toString()) {
                case "bbox.xmin" -> box[0] = real(known.minValue());
                case "bbox.ymin" -> box[1] = real(known.minValue());
                case "bbox.xmax" -> box[2] = real(known.maxValue());
                case "bbox.ymax" -> box[3] = real(known.maxValue());
                default -> {
                }
            }
        }
        return box;
    }

    private static double real(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getDouble();
    }

    private static long start(ColumnMetaData column) {
        Long dictionary = column.dictionaryPageOffset();
        return dictionary != null && dictionary > 0 ? Math.min(dictionary, column.dataPageOffset()) : column.dataPageOffset();
    }

    private static float real(ColumnReader column, int i, float otherwise) {
        Validity known = column.getLeafValidity();
        return known.isNull(i) ? otherwise : (float) column.getDoubles()[i];
    }

    private static int whole(ColumnReader column, int i) {
        return column.getLeafValidity().isNull(i) ? 0 : column.getInts()[i];
    }
}
