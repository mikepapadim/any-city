package demo.app;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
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
    static final int BLOCK = 7; // bottom, top, red, green, blue, where the height is from, when it began to grow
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
    Plan plan = new Plan(List.of(), new float[0], new byte[0], new float[0]);

    /** Shows another city. Only for the thread that owns the GPU. */
    void show(Plan next) {
        plan = next;
        copy(next.walls, 4 * next.wallCount, walls);
        copy(next.owners, next.wallCount, owners);
        copy(next.blocks, BLOCK * next.blockCount, blocks);
        copy(next.first, next.blockCount + 1, first);
        copy(next.cells, next.cells.length, cells);
        copy(next.lists, next.lists.length, lists);
        copy(next.tops, next.tops.length, tops);
    }

    private static void copy(float[] from, int count, FloatArray to) {
        MemorySegment.copy(from, 0, to.getSegment(), ValueLayout.JAVA_FLOAT, 0, count);
    }

    private static void copy(int[] from, int count, IntArray to) {
        MemorySegment.copy(from, 0, to.getSegment(), ValueLayout.JAVA_INT, 0, count);
    }

    /** The same on the heap, so that it can be made while another city is on show. */
    static final class Plan {

        final List<Building> buildings = new ArrayList<>(); // that of each block
        final int blockCount;
        final int wallCount;
        final int left; // buildings that did not fit
        final float top;
        private final float[] walls;
        private final int[] owners;
        private final float[] blocks;
        private final int[] first;
        private final int[] cells = new int[2 * CELLS * CELLS + 1];
        private final int[] lists;
        private final float[] tops = new float[CELLS * CELLS];

        /**
         * @param heights
         *     the top of each building
         * @param born
         *     when each began to grow, in seconds
         */
        Plan(List<Building> all, float[] heights, byte[] sources, float[] born) {
            var keep = new int[all.size()];
            int blocksNow = 0;
            int wallsNow = 0;
            int lost = 0;
            var replaced = replaced(all);
            for (int b = 0; b < all.size(); b++) {
                float[] w = all.get(b).walls();
                if (replaced[b]) {
                    continue;
                }
                boolean fits = blocksNow < BLOCKS && wallsNow + w.length / 4 <= WALLS;
                for (int i = 0; fits && i < w.length; i++) {
                    fits = Math.abs(w[i]) < EDGE - 1;
                }
                if (fits) {
                    keep[blocksNow++] = b;
                    wallsNow += w.length / 4;
                } else {
                    lost++;
                }
            }
            blockCount = blocksNow;
            wallCount = wallsNow;
            left = lost;
            walls = new float[4 * wallCount];
            owners = new int[wallCount];
            blocks = new float[BLOCK * blockCount];
            first = new int[blockCount + 1];
            float highest = 0;
            int wall = 0;
            for (int b = 0; b < blockCount; b++) {
                var building = all.get(keep[b]);
                buildings.add(building);
                float[] w = building.walls();
                first[b] = wall;
                System.arraycopy(w, 0, walls, 4 * wall, w.length);
                for (int i = 0; i < w.length / 4; i++) {
                    owners[wall++] = b;
                }
                int at = BLOCK * b;
                float height = Math.max(heights[keep[b]], building.base() + 1);
                blocks[at] = building.base();
                blocks[at + 1] = height;
                paint(at, height, w);
                blocks[at + 5] = sources[keep[b]];
                blocks[at + 6] = born[keep[b]];
                highest = Math.max(highest, height);
            }
            first[blockCount] = wall;
            top = highest;
            lists = index();
        }

        /** Which outlines are not needed, because the parts of the building are there. */
        private static boolean[] replaced(List<Building> all) {
            var parts = all.stream().filter(b -> b.role() == Building.PART).toList();
            var replaced = new boolean[all.size()];
            for (int b = 0; b < replaced.length && !parts.isEmpty(); b++) {
                var building = all.get(b);
                if (building.role() == Building.OUTLINE) {
                    float[] w = building.walls();
                    replaced[b] = parts.stream().anyMatch(part -> {
                        float[] p = part.walls();
                        return inside(w, 0, w.length / 4, (p[0] + p[2] + p[4 * (p.length / 8)]) / 3, (p[1] + p[3] + p[4 * (p.length / 8) + 1]) / 3);
                    });
                }
            }
            return replaced;
        }

        private static final float[][] WALLS_LOOK = {{.52f, .43f, .34f}, {.60f, .54f, .45f}, {.42f, .24f, .18f}, {.47f, .46f, .44f}, {.62f, .60f, .56f}, {.36f, .27f, .22f}};
        private static final float[][] TOWERS_LOOK = {{.26f, .31f, .36f}, {.34f, .37f, .39f}, {.46f, .42f, .36f}, {.19f, .23f, .28f}, {.50f, .49f, .47f}};

        /** The colours are made up: hardly any are mapped. */
        private void paint(int at, float height, float[] w) {
            int seed = Float.floatToIntBits(w[0]) * 31 + Float.floatToIntBits(w[1]);
            seed = (seed ^ seed >>> 15) * 0x2c1b3c6d;
            seed = (seed ^ seed >>> 12) * 0x297a2d39;
            seed ^= seed >>> 16;
            float[][] looks = height > 70 ? TOWERS_LOOK : WALLS_LOOK;
            float[] look = looks[(seed & 0xffff) % looks.length];
            float light = 0.85f + 0.3f * ((seed >>> 16 & 0xff) / 255f);
            for (int i = 0; i < 3; i++) {
                blocks[at + 2 + i] = look[i] * light;
            }
        }

        /** Which walls and blocks are in which square: once to count them, once to write them down. */
        private int[] index() {
            int squares = CELLS * CELLS;
            var counts = new int[2 * squares + 1];
            visit((cell, entry) -> counts[cell]++);
            int sum = 0;
            for (int i = 0; i <= 2 * squares; i++) {
                int count = counts[i];
                counts[i] = sum;
                cells[i] = sum;
                sum += count;
            }
            if (sum > ENTRIES) {
                throw new IllegalStateException("this city has too many walls: " + sum);
            }
            var entries = new int[sum];
            visit((cell, entry) -> entries[counts[cell]++] = entry);
            return entries;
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
                int from = first[b];
                int to = first[b + 1];
                for (int w = from; w < to; w++) {
                    west = Math.min(west, walls[4 * w]);
                    east = Math.max(east, walls[4 * w]);
                    low = Math.min(low, walls[4 * w + 1]);
                    high = Math.max(high, walls[4 * w + 1]);
                }
                float height = blocks[BLOCK * b + 1];
                for (int y = cell(low); y <= cell(high); y++) {
                    for (int x = cell(west); x <= cell(east); x++) {
                        boolean touched = false;
                        for (int w = from; w < to; w++) {
                            if (crosses(w, x, y)) {
                                touched = true;
                                visitor.at(2 * (y * CELLS + x), w);
                            }
                        }
                        if (touched || inside(walls, from, to, (x + 0.5f) * CELL - EDGE, (y + 0.5f) * CELL - EDGE)) {
                            visitor.at(2 * (y * CELLS + x) + 1, touched ? b : -1 - b);
                            tops[y * CELLS + x] = Math.max(tops[y * CELLS + x], height);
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
            float ax = walls[4 * wall];
            float ay = walls[4 * wall + 1];
            float dx = walls[4 * wall + 2] - ax;
            float dy = walls[4 * wall + 3] - ay;
            float half = CELL / 2 + 0.05f;
            float cx = (x + 0.5f) * CELL - EDGE;
            float cy = (y + 0.5f) * CELL - EDGE;
            if (Math.min(ax, ax + dx) > cx + half || Math.max(ax, ax + dx) < cx - half || Math.min(ay, ay + dy) > cy + half || Math.max(ay, ay + dy) < cy - half) {
                return false;
            }
            return Math.abs(dx * (cy - ay) - dy * (cx - ax)) <= half * (Math.abs(dx) + Math.abs(dy));
        }

        static boolean inside(float[] walls, int from, int to, float x, float y) {
            boolean in = false;
            for (int w = from; w < to; w++) {
                float ay = walls[4 * w + 1];
                float by = walls[4 * w + 3];
                if (ay > y != by > y && x < walls[4 * w] + (y - ay) / (by - ay) * (walls[4 * w + 2] - walls[4 * w])) {
                    in = !in;
                }
            }
            return in;
        }

        float height(int block) {
            return blocks[BLOCK * block + 1];
        }

        int source(int block) {
            return (int) blocks[BLOCK * block + 5];
        }
    }
}
