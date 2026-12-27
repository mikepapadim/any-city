package demo.app;

import java.util.Arrays;
import java.util.List;

import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * A city as the rays need it: walls, blocks, and a grid of squares that knows which are where. All arrays keep their size, so another city
 * needs no new kernels.
 */
final class City {

    static final int CELLS = 256; // squares on each side
    static final float CELL = 24; // metres
    static final float EDGE = CELLS * CELL / 2;
    static final int WALLS = 1 << 20;
    static final int BLOCKS = 1 << 17;
    static final int ENTRIES = 1 << 22;
    static final int BLOCK = 6; // bottom, top, red, green, blue, where the height is from
    static final int MAPPED = 0;
    static final int FLOORS = 1;
    static final int GUESSED = 2;

    final FloatArray walls = new FloatArray(4 * WALLS);
    final IntArray owners = new IntArray(WALLS); // the block of each wall
    final FloatArray blocks = new FloatArray(BLOCK * BLOCKS);
    final IntArray first = new IntArray(BLOCKS + 1); // the first wall of each block
    final IntArray cells = new IntArray(2 * CELLS * CELLS + 1); // where in the lists the walls of a square begin, and its blocks
    final IntArray lists = new IntArray(ENTRIES); // a block that covers the whole square is there as -1 - block
    final FloatArray tops = new FloatArray(CELLS * CELLS); // the highest point in each square
    int blockCount;
    int wallCount;
    int left; // buildings that did not fit
    float top;

    /** @param heights the top of each building */
    void build(List<Building> buildings, float[] heights, byte[] sources) {
        blockCount = 0;
        wallCount = 0;
        left = 0;
        top = 0;
        Arrays.fill(topsNow, 0);
        for (int b = 0; b < buildings.size(); b++) {
            var building = buildings.get(b);
            float[] w = building.walls();
            boolean fits = blockCount < BLOCKS && wallCount + w.length / 4 <= WALLS;
            for (int i = 0; fits && i < w.length; i++) {
                fits = Math.abs(w[i]) < EDGE - 1;
            }
            if (!fits) {
                left++;
                continue;
            }
            first.set(blockCount, wallCount);
            for (int i = 0; i < w.length; i += 4) {
                for (int j = 0; j < 4; j++) {
                    walls.set(4 * wallCount + j, w[i + j]);
                }
                owners.set(wallCount++, blockCount);
            }
            float height = Math.max(heights[b], building.base() + 1);
            int at = BLOCK * blockCount;
            blocks.set(at, building.base());
            blocks.set(at + 1, height);
            paint(at, building, w);
            blocks.set(at + 5, sources[b]);
            top = Math.max(top, height);
            blockCount++;
        }
        first.set(blockCount, wallCount);
        index();
    }

    private void paint(int at, Building building, float[] w) {
        int seed = Float.floatToIntBits(w[0]) * 31 + Float.floatToIntBits(w[1]);
        seed = (seed ^ seed >>> 15) * 0x2c1b3c6d;
        seed = (seed ^ seed >>> 12) * 0x297a2d39;
        float light = 0.50f + 0.28f * ((seed >>> 8 & 0xff) / 255f);
        float warm = 0.10f * ((seed >>> 16 & 0xff) / 255f);
        blocks.set(at + 2, light + warm * 0.4f);
        blocks.set(at + 3, light - warm * 0.15f);
        blocks.set(at + 4, light - warm);
    }

    private final float[] topsNow = new float[CELLS * CELLS];

    /** Which walls and blocks are in which square: once to count them, once to write them down. */
    private void index() {
        int squares = CELLS * CELLS;
        var counts = new int[2 * squares + 1];
        visit((cell, entry) -> counts[cell]++);
        int sum = 0;
        for (int i = 0; i <= 2 * squares; i++) {
            int count = counts[i];
            counts[i] = sum;
            sum += count;
        }
        if (sum > ENTRIES) {
            throw new IllegalStateException("this city has too many walls: " + sum);
        }
        for (int i = 0; i <= 2 * squares; i++) {
            cells.set(i, counts[i]);
        }
        visit((cell, entry) -> lists.set(counts[cell]++, entry));
        for (int i = 0; i < squares; i++) {
            tops.set(i, topsNow[i]);
        }
    }

    private interface Visitor {
        void at(int cell, int entry);
    }

    private void visit(Visitor visitor) {
        for (int b = 0; b < blockCount; b++) {
            float low = Float.MAX_VALUE;
            float high = -Float.MAX_VALUE;
            float west = Float.MAX_VALUE;
            float east = -Float.MAX_VALUE;
            int from = first.get(b);
            int to = first.get(b + 1);
            for (int w = from; w < to; w++) {
                west = Math.min(west, walls.get(4 * w));
                east = Math.max(east, walls.get(4 * w));
                low = Math.min(low, walls.get(4 * w + 1));
                high = Math.max(high, walls.get(4 * w + 1));
            }
            float height = blocks.get(BLOCK * b + 1);
            for (int y = cell(low); y <= cell(high); y++) {
                for (int x = cell(west); x <= cell(east); x++) {
                    boolean touched = false;
                    for (int w = from; w < to; w++) {
                        if (crosses(w, x, y)) {
                            touched = true;
                            visitor.at(2 * (y * CELLS + x), w);
                        }
                    }
                    if (touched || inside(from, to, (x + 0.5f) * CELL - EDGE, (y + 0.5f) * CELL - EDGE)) {
                        visitor.at(2 * (y * CELLS + x) + 1, touched ? b : -1 - b);
                        topsNow[y * CELLS + x] = Math.max(topsNow[y * CELLS + x], height);
                    }
                }
            }
        }
    }

    private static int cell(float metres) {
        return (int) ((metres + EDGE) / CELL);
    }

    /** Whether a wall runs through a square, a little wider than it is, so that rounding loses none. */
    private boolean crosses(int wall, int x, int y) {
        float ax = walls.get(4 * wall);
        float ay = walls.get(4 * wall + 1);
        float dx = walls.get(4 * wall + 2) - ax;
        float dy = walls.get(4 * wall + 3) - ay;
        float half = CELL / 2 + 0.05f;
        float cx = (x + 0.5f) * CELL - EDGE;
        float cy = (y + 0.5f) * CELL - EDGE;
        if (Math.min(ax, ax + dx) > cx + half || Math.max(ax, ax + dx) < cx - half || Math.min(ay, ay + dy) > cy + half || Math.max(ay, ay + dy) < cy - half) {
            return false;
        }
        return Math.abs(dx * (cy - ay) - dy * (cx - ax)) <= half * (Math.abs(dx) + Math.abs(dy));
    }

    private boolean inside(int from, int to, float x, float y) {
        boolean in = false;
        for (int w = from; w < to; w++) {
            float ay = walls.get(4 * w + 1);
            float by = walls.get(4 * w + 3);
            if (ay > y != by > y && x < walls.get(4 * w) + (y - ay) / (by - ay) * (walls.get(4 * w + 2) - walls.get(4 * w))) {
                in = !in;
            }
        }
        return in;
    }
}
