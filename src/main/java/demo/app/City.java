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
    static final int BLOCK = 23; // bottom, top, red, green, blue, where the height is from, when it began to grow, and then:
    static final int ROOF = 7; // its shape, see Looks
    static final int FRAME = 8; // middle x and y, direction of the ridge x and y, half the length, half the width
    static final int RISE = 14; // how far a sloped roof goes up, or how far a flat one lies below the edge
    static final int SLOPE = 15; // across the ridge, and along it, 0 for a gable
    static final int FACADE = 17;
    static final int TILES = 18; // red, green, blue
    static final int SHOP = 21;
    static final int SEED = 22;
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
    Plan plan = new Plan(List.of(), new float[0], new byte[0], new float[0], 0, 0);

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
        final int[] owner; // the block of the building, for the boxes on roofs; for all others itself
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
        Plan(List<Building> all, float[] heights, byte[] sources, float[] born, double lon, double lat) {
            var looks = new Looks(lon, lat);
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
            int real = blocksNow;
            var frames = new Looks.Frame[real];
            var roofs = new int[real];
            var boxes = new ArrayList<Box>();
            for (int b = 0; b < real; b++) {
                var building = all.get(keep[b]);
                float height = Math.max(heights[keep[b]], building.base() + 1);
                int seed = Looks.seed(building.walls());
                frames[b] = Looks.Frame.of(building.walls());
                roofs[b] = looks.roof(building, frames[b], height, seed);
                if (roofs[b] == Looks.FLAT && frames[b] != null && height > 9 && building.role() != Building.PART) {
                    boxes(boxes, building.walls(), frames[b], b, height, seed);
                }
            }
            while (blocksNow + boxes.size() > BLOCKS || wallsNow + 4 * boxes.size() > WALLS) {
                boxes.removeLast();
            }
            blockCount = blocksNow + boxes.size();
            wallCount = wallsNow + 4 * boxes.size();
            owner = new int[blockCount];
            left = lost;
            walls = new float[4 * wallCount];
            owners = new int[wallCount];
            blocks = new float[BLOCK * blockCount];
            first = new int[blockCount + 1];
            float highest = 0;
            int wall = 0;
            for (int b = 0; b < real; b++) {
                owner[b] = b;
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
                paint(at, height, building, looks, frames[b], roofs[b]);
                blocks[at + 5] = sources[keep[b]];
                blocks[at + 6] = born[keep[b]];
                highest = Math.max(highest, height);
            }
            for (int i = 0; i < boxes.size(); i++) {
                var box = boxes.get(i);
                int b = real + i;
                int at = BLOCK * b;
                int its = BLOCK * box.block;
                owner[b] = box.block;
                buildings.add(buildings.get(box.block));
                first[b] = wall;
                System.arraycopy(box.walls, 0, walls, 4 * wall, 16);
                for (int j = 0; j < 4; j++) {
                    owners[wall++] = b;
                }
                System.arraycopy(blocks, its, blocks, at, BLOCK);
                blocks[at] = blocks[its + 1] - 1;
                blocks[at + 1] = blocks[its + 1] + box.height;
                blocks[at + RISE] = 0;
                blocks[at + FACADE] = Looks.BLANK;
                for (int j = 0; j < 3; j++) {
                    blocks[at + 2 + j] = 0.5f * blocks[its + 2 + j] + 0.2f;
                }
                highest = Math.max(highest, blocks[at + 1]);
            }
            first[blockCount] = wall;
            top = highest;
            lists = index();
            for (int b = 0; b < real; b++) {
                if (roofs[b] != Looks.FLAT) {
                    slope(b, roofs[b], frames[b], looks, all.get(keep[b]));
                }
            }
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

        /** On a flat roof: a lift, a stairwell, machines for the air. */
        private record Box(float[] walls, float height, int block) {
        }

        private static void boxes(List<Box> boxes, float[] w, Looks.Frame frame, int block, float height, int seed) {
            float area = Shapes.area(w);
            int count = area < 130 ? 0 : area < 500 ? 1 : area < 1500 ? 2 : 4;
            for (int i = 0; i < count; i++) {
                float half = (i == 0 ? 2.2f : 1.2f) + 1.6f * Looks.chance(seed, 20 + i);
                float deep = (i == 0 ? 1.7f : 1.0f) + 1.2f * Looks.chance(seed, 30 + i);
                float u = (Looks.chance(seed, 40 + i) - .5f) * 1.5f * (frame.length() - half);
                float v = (Looks.chance(seed, 50 + i) - .5f) * 1.3f * (frame.width() - deep);
                var x = new float[4];
                var y = new float[4];
                boolean on = true;
                for (int c = 0; c < 4; c++) {
                    float cu = u + (c == 0 || c == 3 ? -half : half);
                    float cv = v + (c < 2 ? -deep : deep);
                    x[c] = frame.x() + cu * frame.ax() - cv * frame.ay();
                    y[c] = frame.y() + cu * frame.ay() + cv * frame.ax();
                    on = on && inside(w, 0, w.length / 4, x[c], y[c]);
                }
                if (on) {
                    boxes.add(new Box(new float[] {x[0], y[0], x[1], y[1], x[1], y[1], x[2], y[2], x[2], y[2], x[3], y[3], x[3], y[3], x[0], y[0]}, (i == 0 ? 2.4f : 1.1f) + 1.2f * Looks.chance(seed, 60 + i), block));
                }
            }
        }

        private void paint(int at, float height, Building building, Looks looks, Looks.Frame frame, int roof) {
            int seed = Looks.seed(building.walls());
            int facade = looks.facade(building, height, seed);
            System.arraycopy(looks.colour(building, facade, seed), 0, blocks, at + 2, 3);
            System.arraycopy(looks.roofColour(building, roof, seed), 0, blocks, at + TILES, 3);
            blocks[at + FACADE] = facade;
            blocks[at + SHOP] = building.base() == 0 && looks.shop(building, height, seed) ? 1 : 0;
            blocks[at + SEED] = seed & 0xffff;
            if (roof == Looks.FLAT && building.role() != Building.PART && height > 6) {
                blocks[at + RISE] = 0.5f + 0.5f * Looks.chance(seed, 10);
            }
        }

        /** Gives a building a sloped roof. In a row of houses the ridge runs from neighbour to neighbour. */
        private void slope(int b, int roof, Looks.Frame frame, Looks looks, Building building) {
            boolean ends = built(b, frame, frame.length() + .8f, 0) && built(b, frame, -frame.length() - .8f, 0);
            boolean sides = built(b, frame, 0, frame.width() + .8f) && built(b, frame, 0, -frame.width() - .8f);
            boolean mapped = building.roof() != null;
            if (sides && !ends && frame.length() < 11) {
                frame = frame.turned();
                ends = true;
            }
            if (ends && roof == Looks.HIPPED && !mapped) {
                roof = Looks.GABLED;
            }
            int at = BLOCK * b;
            float rise = looks.rise(roof, frame, blocks[at + 1] - blocks[at], Looks.seed(building.walls()));
            float slope = rise / (roof == Looks.MANSARD ? Math.min(1.5f, frame.width() * .6f) : frame.width());
            blocks[at + ROOF] = roof;
            blocks[at + FRAME] = frame.x();
            blocks[at + FRAME + 1] = frame.y();
            blocks[at + FRAME + 2] = frame.ax();
            blocks[at + FRAME + 3] = frame.ay();
            blocks[at + FRAME + 4] = frame.length();
            blocks[at + FRAME + 5] = frame.width();
            blocks[at + RISE] = rise;
            blocks[at + SLOPE] = slope;
            blocks[at + SLOPE + 1] = roof == Looks.GABLED || ends ? 0 : roof == Looks.HIPPED ? Math.max(slope, rise / frame.length()) : slope;
        }

        /** Whether another building stands at a place, given along and across the frame of this one. */
        private boolean built(int b, Looks.Frame frame, float u, float v) {
            float x = frame.x() + u * frame.ax() - v * frame.ay();
            float y = frame.y() + u * frame.ay() + v * frame.ax();
            if (Math.abs(x) >= EDGE || Math.abs(y) >= EDGE) {
                return false;
            }
            int cell = cell(y) * CELLS + cell(x);
            for (int i = cells[2 * cell + 1]; i < cells[2 * cell + 2]; i++) {
                int other = lists[i] < 0 ? -1 - lists[i] : lists[i];
                if (other != b && blocks[BLOCK * other] == 0 && (lists[i] < 0 || inside(walls, first[other], first[other + 1], x, y))) {
                    return true;
                }
            }
            return false;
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
            return blocks[BLOCK * owner[block] + 1];
        }

        int source(int block) {
            return (int) blocks[BLOCK * block + 5];
        }
    }
}
