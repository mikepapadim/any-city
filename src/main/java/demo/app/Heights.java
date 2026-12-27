package demo.app;

import java.util.Arrays;
import java.util.List;

/** How high each building is: as mapped, or by its floors, or guessed. */
final class Heights {

    static final float FLOOR = 3.2f; // metres
    private static final int NEAR = 9;
    private static final int KNOWN = 10; // neighbours with a known height that the network sees
    private static final List<String> USES = List.of("house", "detached", "semidetached_house", "terrace", "apartments", "residential", "garage", "garages", "shed", "roof", "commercial", "retail", "office",
            "industrial", "warehouse", "school", "university", "church", "hotel", "hospital", "public", "civic");
    private static final List<String> KINDS = List.of("residential", "commercial", "outbuilding", "education", "industrial", "religious", "civic", "medical", "transportation", "service", "entertainment");
    private static final int FIRST = 29;
    static final int FEATURES = FIRST + 4 * KNOWN + USES.size() + KINDS.size();

    /** For the training: the same buildings in a city where everything is higher or lower by a factor, given as its logarithm. */
    static void stretch(float[] rows, int at, float by) {
        if (rows[at + 1] == 0) {
            rows[at] += by;
        }
        for (int i : new int[] {2, 3, 4, 22, 25, 28}) {
            rows[at + i] += by;
        }
        for (int i = 0; i < KNOWN; i++) {
            if (rows[at + FIRST + 4 * i + 1] > 0) {
                rows[at + FIRST + 4 * i] += by;
            }
        }
    }

    /** @param sources one of {@link City#MAPPED}, {@link City#FLOORS}, {@link City#GUESSED} */
    record Known(float[] heights, byte[] sources) {
    }

    private Heights() {
    }

    /** Mapped heights and floors; NaN where neither is known. */
    static Known known(List<Building> all) {
        int n = all.size();
        var heights = new float[n];
        var sources = new byte[n];
        for (int i = 0; i < n; i++) {
            var b = all.get(i);
            boolean mapped = b.height() > 0; // false for NaN
            sources[i] = (byte) (mapped ? City.MAPPED : b.floors() > 0 ? City.FLOORS : City.GUESSED);
            heights[i] = mapped ? b.height() : b.floors() > 0 ? b.base() + b.floors() * FLOOR : Float.NaN;
        }
        return new Known(heights, sources);
    }

    /** The simple rule for all that is not known: the median of the nearest that are. */
    static Known simple(List<Building> all) {
        var known = known(all);
        var near = neighbours(all, known.heights);
        var heights = known.heights.clone();
        for (int i = 0; i < heights.length; i++) {
            if (Float.isNaN(heights[i])) {
                float[] w = all.get(i).walls();
                heights[i] = near.median(w[0], w[1], NEAR, 9);
            }
        }
        return new Known(heights, known.sources);
    }

    static Neighbours neighbours(List<Building> all, float[] heights) {
        var near = new Neighbours();
        for (int i = 0; i < heights.length; i++) {
            var b = all.get(i);
            if (b.role() != Building.PART && !Float.isNaN(heights[i])) {
                near.add(b.walls()[0], b.walls()[1], heights[i], log(Shapes.area(b.walls())));
            }
        }
        return near;
    }

    /** What the network is told of some buildings: their outline and use, what stands around them, and the nearest known heights. */
    static float[] features(List<Building> all, float[] known, int[] which) {
        int side = Neighbours.SIDE;
        var covered = new float[side * side];
        var count = new float[side * side];
        var areas = new float[all.size()];
        for (int i = 0; i < areas.length; i++) {
            var b = all.get(i);
            areas[i] = Shapes.area(b.walls());
            if (b.role() != Building.PART) {
                int s = Neighbours.square(b.walls()[1]) * side + Neighbours.square(b.walls()[0]);
                covered[s] += areas[i];
                count[s]++;
            }
        }
        var near = neighbours(all, known);
        var logs = new float[known.length];
        int logCount = 0;
        for (float height : known) {
            if (!Float.isNaN(height)) {
                logs[logCount++] = log(height);
            }
        }
        Arrays.sort(logs, 0, logCount);
        float middle = logCount == 0 ? log(9) : logs[logCount / 2];
        float high = logCount == 0 ? log(20) : logs[logCount * 9 / 10];
        float[] bySize = bySize(all, known, areas, middle);
        var out = new float[which.length * FEATURES];
        for (int n = 0; n < which.length; n++) {
            var b = all.get(which[n]);
            float[] w = b.walls();
            int at = n * FEATURES;
            float around = 0;
            float west = Float.MAX_VALUE;
            float east = -Float.MAX_VALUE;
            float south = Float.MAX_VALUE;
            float north = -Float.MAX_VALUE;
            for (int i = 0; i < w.length; i += 4) {
                around += (float) Math.hypot(w[i + 2] - w[i], w[i + 3] - w[i + 1]);
                west = Math.min(west, w[i]);
                east = Math.max(east, w[i]);
                south = Math.min(south, w[i + 1]);
                north = Math.max(north, w[i + 1]);
            }
            float area = Math.max(areas[which[n]], 1);
            float built = 0;
            float houses = 0;
            float builtWide = 0;
            float housesWide = 0;
            int cx = Neighbours.square(w[0]);
            int cy = Neighbours.square(w[1]);
            for (int y = Math.max(cy - 3, 0); y <= Math.min(cy + 3, side - 1); y++) {
                for (int x = Math.max(cx - 3, 0); x <= Math.min(cx + 3, side - 1); x++) {
                    int s = y * side + x;
                    builtWide += covered[s];
                    housesWide += count[s];
                    if (Math.abs(x - cx) <= 1 && Math.abs(y - cy) <= 1) {
                        built += covered[s];
                        houses += count[s];
                    }
                }
            }
            float rule = log(near.median(w[0], w[1], NEAR, 9));
            out[at] = b.floors() > 0 ? log(b.floors() * FLOOR) : rule; // the network says how far this is off
            out[at + 1] = b.floors() > 0 ? 1 : 0;
            out[at + 2] = rule - 2.3f;
            out[at + 3] = middle - 2.3f;
            out[at + 4] = high - 2.3f;
            out[at + 5] = (float) Math.log1p(logCount) / 5 - 1;
            out[at + 6] = log(area) / 2 - 2.5f;
            out[at + 7] = log(Math.max(around, 1)) - 4;
            out[at + 8] = (float) (4 * Math.PI * area / Math.max(around * around, 1));
            out[at + 9] = log(w.length / 4f) - 2;
            out[at + 10] = log(Math.max(east - west, 1)) - 2.7f;
            out[at + 11] = log(Math.max(north - south, 1)) - 2.7f;
            out[at + 12] = area / Math.max((east - west) * (north - south), 1);
            out[at + 13] = built / 90_000;
            out[at + 14] = (float) Math.log1p(houses) / 2 - 2;
            out[at + 15] = builtWide / 490_000;
            out[at + 16] = (float) Math.log1p(housesWide) / 2 - 3;
            out[at + 17] = log(Math.max(built / Math.max(houses, 1), 1)) / 2 - 2.5f;
            out[at + 18] = b.role() == Building.OUTLINE ? 1 : 0;
            out[at + 19] = (float) Math.hypot(w[0], w[1]) / 2000 - 0.7f;
            out[at + 20] = b.floors() > 0 ? log(b.floors()) - 1 : 0;
            out[at + 21] = b.use() == null ? 1 : 0;
            float[] nearest = near.nearest(w[0], w[1], 32, 0);
            float size = log(area);
            for (int kind = 0; kind < 2; kind++) { // the mean of those near, and of those near and as large
                float weights = 0;
                float mean = 0;
                float squares = 0;
                for (int i = 0; i < nearest.length; i += 3) {
                    float weight = (float) Math.exp(-nearest[i] / (kind == 0 ? 60 : 200) - (kind == 0 ? 0.5f : 2.5f) * Math.abs(nearest[i + 2] - size));
                    float height = log(nearest[i + 1]);
                    weights += weight;
                    mean += weight * height;
                    squares += weight * height * height;
                }
                weights += 1e-6f;
                mean /= weights;
                out[at + 22 + 3 * kind] = nearest.length == 0 ? 0 : mean - 2.3f;
                out[at + 23 + 3 * kind] = (float) Math.log(weights + 0.01f) / 3;
                out[at + 24 + 3 * kind] = nearest.length == 0 ? 0.5f : (float) Math.sqrt(Math.max(squares / weights - mean * mean, 0));
            }
            out[at + 28] = bySize[Math.clamp((int) (size * 1.5f), 0, bySize.length - 1)] - 2.3f;
            for (int i = 0; i < KNOWN; i++) {
                boolean there = 3 * i < nearest.length;
                int to = at + FIRST + 4 * i;
                out[to] = there ? log(nearest[3 * i + 1]) - 2.3f : 0;
                out[to + 1] = there ? (float) Math.exp(-nearest[3 * i] / 40) : 0;
                out[to + 2] = there ? (float) Math.exp(-nearest[3 * i] / 250) : 0;
                out[to + 3] = there ? Math.clamp(nearest[3 * i + 2] - size, -3, 3) / 2 : 0;
            }
            int use = b.use() == null ? -1 : USES.indexOf(b.use());
            if (use >= 0) {
                out[at + FIRST + 4 * KNOWN + use] = 1;
            }
            int kind = b.kind() == null ? -1 : KINDS.indexOf(b.kind());
            if (kind >= 0) {
                out[at + FIRST + 4 * KNOWN + USES.size() + kind] = 1;
            }
        }
        return out;
    }

    /** How high buildings of a size are in this city: the mean logarithm for each step of area, held near that of all where few are known. */
    private static float[] bySize(List<Building> all, float[] known, float[] areas, float middle) {
        var sum = new float[16];
        var count = new float[16];
        for (int i = 0; i < known.length; i++) {
            if (!Float.isNaN(known[i]) && all.get(i).role() != Building.PART) {
                int step = Math.clamp((int) (log(areas[i]) * 1.5f), 0, 15);
                sum[step] += log(known[i]);
                count[step]++;
            }
        }
        for (int i = 0; i < 16; i++) {
            sum[i] = (sum[i] + 5 * middle) / (count[i] + 5);
        }
        return sum;
    }

    private static float log(float x) {
        return (float) Math.log(Math.max(x, 0.5f));
    }

    /** Finds the nearest buildings with a known height, by squares of 100 metres. */
    static final class Neighbours {

        static final int SIDE = 64;
        private static final float SQUARE = 100;
        private final float[][] squares = new float[SIDE * SIDE][];
        private final int[] counts = new int[SIDE * SIDE];

        void add(float x, float y, float height, float size) {
            int s = square(y) * SIDE + square(x);
            if (squares[s] == null) {
                squares[s] = new float[32];
            } else if (squares[s].length == 4 * counts[s]) {
                squares[s] = Arrays.copyOf(squares[s], 2 * squares[s].length);
            }
            int at = 4 * counts[s]++;
            squares[s][at] = x;
            squares[s][at + 1] = y;
            squares[s][at + 2] = height;
            squares[s][at + 3] = size;
        }

        /** The nearest: how far, how high, and the logarithm of the area, for each. Fewer if there are not so many within 700 metres. */
        float[] nearest(float x, float y, int count, float notCloserThan) {
            var best = new float[3 * count];
            int found = 0;
            int cx = square(x);
            int cy = square(y);
            for (int ring = 0; ring <= 7; ring++) {
                if (found == count && best[3 * count - 3] <= (ring - 1) * SQUARE) {
                    break;
                }
                for (int sy = Math.max(cy - ring, 0); sy <= Math.min(cy + ring, SIDE - 1); sy++) {
                    for (int sx = Math.max(cx - ring, 0); sx <= Math.min(cx + ring, SIDE - 1); sx++) {
                        if (Math.max(Math.abs(sx - cx), Math.abs(sy - cy)) != ring) {
                            continue;
                        }
                        int s = sy * SIDE + sx;
                        for (int i = 0; i < counts[s]; i++) {
                            float dx = squares[s][4 * i] - x;
                            float dy = squares[s][4 * i + 1] - y;
                            float far = (float) Math.sqrt(dx * dx + dy * dy);
                            if (far < notCloserThan || found == count && far >= best[3 * count - 3]) {
                                continue;
                            }
                            int at = found < count ? found++ : count - 1;
                            while (at > 0 && best[3 * at - 3] > far) {
                                System.arraycopy(best, 3 * at - 3, best, 3 * at, 3);
                                at--;
                            }
                            best[3 * at] = far;
                            best[3 * at + 1] = squares[s][4 * i + 2];
                            best[3 * at + 2] = squares[s][4 * i + 3];
                        }
                    }
                }
            }
            return found == count ? best : Arrays.copyOf(best, 3 * found);
        }

        float median(float x, float y, int count, float otherwise) {
            float[] near = nearest(x, y, count, 0);
            if (near.length == 0) {
                return otherwise;
            }
            var heights = new float[near.length / 3];
            for (int i = 0; i < heights.length; i++) {
                heights[i] = near[3 * i + 1];
            }
            Arrays.sort(heights);
            return heights[heights.length / 2];
        }

        static int square(float metres) {
            return Math.clamp((int) ((metres + SIDE * SQUARE / 2) / SQUARE), 0, SIDE - 1);
        }
    }
}
