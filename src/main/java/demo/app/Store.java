package demo.app;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import dev.hardwood.InputFile;
import dev.hardwood.OutputFile;
import dev.hardwood.metadata.PhysicalType;
import dev.hardwood.metadata.RepetitionType;
import dev.hardwood.reader.ParquetFileReader;
import dev.hardwood.schema.ColumnProjection;
import dev.hardwood.schema.FileSchema;
import dev.hardwood.writer.ParquetFileWriter;

/** Keeps cities that were read once: Parquet again, written by Hardwood. Outlines are in steps of 10 cm, which makes them small. */
final class Store {

    private static final FileSchema SCHEMA = FileSchema.builder("city")
            .primitive("outline", PhysicalType.BYTE_ARRAY, RepetitionType.REQUIRED)
            .primitive("height", PhysicalType.FLOAT, RepetitionType.REQUIRED) // NaN: nobody knows
            .primitive("base", PhysicalType.FLOAT, RepetitionType.REQUIRED)
            .primitive("floors", PhysicalType.INT32, RepetitionType.REQUIRED)
            .primitive("role", PhysicalType.INT32, RepetitionType.REQUIRED)
            .primitive("kind", PhysicalType.BYTE_ARRAY, RepetitionType.REQUIRED)
            .primitive("use", PhysicalType.BYTE_ARRAY, RepetitionType.REQUIRED)
            .primitive("look", PhysicalType.BYTE_ARRAY, RepetitionType.REQUIRED) // roof, facade, and their colours, with | between
            .build();

    private Store() {
    }

    static Path file(String release, double lon, double lat) {
        return Path.of(System.getProperty("user.home"), ".cache", "any-city", release + "-2", String.format(java.util.Locale.ROOT, "%.4f_%.4f.parquet", lon, lat));
    }

    static void write(Path file, List<Building> all) throws IOException {
        int n = all.size();
        var outlines = new byte[n][];
        var heights = new float[n];
        var bases = new float[n];
        var floors = new int[n];
        var roles = new int[n];
        var kinds = new byte[n][];
        var uses = new byte[n][];
        var looks = new byte[n][];
        for (int i = 0; i < n; i++) {
            var b = all.get(i);
            outlines[i] = pack(b.walls());
            heights[i] = b.height();
            bases[i] = b.base();
            floors[i] = b.floors();
            roles[i] = b.role();
            kinds[i] = text(b.kind());
            uses[i] = text(b.use());
            looks[i] = text(b.roof() == null && b.facade() == null && b.colour() == null && b.roofColour() == null ? null : plain(b.roof()) + "|" + plain(b.facade()) + "|" + plain(b.colour()) + "|" + plain(b.roofColour()));
        }
        Files.createDirectories(file.toAbsolutePath().getParent());
        var half = file.resolveSibling(file.getFileName() + ".part");
        try (var writer = ParquetFileWriter.create(OutputFile.of(half), SCHEMA)) {
            writer.columnWriter().writeBatch(batch -> batch.bytes("outline", outlines).floats("height", heights).floats("base", bases)
                    .ints("floors", floors).ints("role", roles).bytes("kind", kinds).bytes("use", uses).bytes("look", looks));
        }
        Files.move(half, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static List<Building> read(InputFile file) throws IOException {
        var all = new ArrayList<Building>();
        try (var parquet = ParquetFileReader.open(file); var reader = parquet.columnReaders(ColumnProjection.all())) {
            while (reader.nextBatch()) {
                var outlines = reader.getColumnReader("outline").getBinaries();
                float[] heights = reader.getColumnReader("height").getFloats();
                float[] bases = reader.getColumnReader("base").getFloats();
                int[] floors = reader.getColumnReader("floors").getInts();
                int[] roles = reader.getColumnReader("role").getInts();
                var kinds = reader.getColumnReader("kind").getBinaries();
                var uses = reader.getColumnReader("use").getBinaries();
                var looks = reader.getColumnReader("look").getBinaries();
                for (int i = 0; i < reader.getRecordCount(); i++) {
                    String[] look = looks[i].length == 0 ? NOTHING : text(looks[i]).split("\\|", -1);
                    all.add(new Building(unpack(outlines[i]), heights[i], bases[i], floors[i], text(kinds[i]), text(uses[i]), roles[i], known(look[0]), known(look[1]), known(look[2]), known(look[3])));
                }
            }
        }
        return all;
    }

    private static final String[] NOTHING = {"", "", "", ""};

    private static String plain(String text) {
        return text == null ? "" : text.replace('|', ' ');
    }

    private static String known(String text) {
        return text.isEmpty() ? null : text.intern();
    }

    private static byte[] text(String text) {
        return text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] text) {
        return text.length == 0 ? null : new String(text, StandardCharsets.UTF_8).intern();
    }

    /** Rings of points: how many there are, then x and y of each. */
    private static byte[] pack(float[] walls) {
        var out = ByteBuffer.allocate(walls.length + 2 * walls.length).order(ByteOrder.LITTLE_ENDIAN);
        int i = 0;
        while (i < walls.length) {
            int end = i + 4;
            while (end < walls.length && walls[end] == walls[end - 2] && walls[end + 1] == walls[end - 1]) {
                end += 4;
            }
            out.putInt((end - i) / 4);
            for (; i < end; i += 4) {
                out.putShort(step(walls[i])).putShort(step(walls[i + 1]));
            }
        }
        var bytes = new byte[out.position()];
        out.flip().get(bytes);
        return bytes;
    }

    private static short step(float metres) {
        return (short) Math.clamp(Math.round(metres * 10), Short.MIN_VALUE, Short.MAX_VALUE);
    }

    private static float[] unpack(byte[] bytes) {
        var in = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        var walls = new float[bytes.length]; // never too small: a wall is four numbers, and its point here four bytes
        int count = 0;
        while (in.hasRemaining()) {
            int points = in.getInt();
            int first = count;
            for (int i = 0; i < points; i++) {
                float x = in.getShort() / 10f;
                float y = in.getShort() / 10f;
                walls[count] = x;
                walls[count + 1] = y;
                int before = i == 0 ? first + 4 * (points - 1) : count - 4;
                walls[before + 2] = x;
                walls[before + 3] = y;
                count += 4;
            }
        }
        return java.util.Arrays.copyOf(walls, count);
    }
}
