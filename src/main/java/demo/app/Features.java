package demo.app;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/** What the network of docs/height-network.md is told about buildings. */
final class Features {

    private static final int KNOWN = 10; // neighbours with a known height that the network sees
    private static final List<String> USES = List.of("house", "detached", "semidetached_house", "terrace", "apartments", "residential", "garage", "garages", "shed", "roof", "commercial", "retail", "office",
            "industrial", "warehouse", "school", "university", "church", "hotel", "hospital", "public", "civic");
    private static final List<String> KINDS = List.of("residential", "commercial", "outbuilding", "education", "industrial", "religious", "civic", "medical", "transportation", "service", "entertainment");
    private static final int FIRST = 29;
    static final int COUNT = FIRST + 4 * KNOWN + USES.size() + KINDS.size();

    private Features() {
    }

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

    /** What the network is told of some buildings: their outline and use, what stands around them, and the nearest known heights. */
    static float[] features(List<Building> all, float[] known, int[] which) {
        int side = Heights.Neighbours.SIDE;
        var covered = new float[side * side];
        var count = new float[side * side];
        var areas = new float[all.size()];
        for (int i = 0; i < areas.length; i++) {
            var b = all.get(i);
            areas[i] = Shapes.area(b.walls());
            if (b.role() != Building.PART) {
                int s = Heights.Neighbours.square(b.walls()[1]) * side + Heights.Neighbours.square(b.walls()[0]);
                covered[s] += areas[i];
                count[s]++;
            }
        }
        var near = Heights.neighbours(all, known);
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
        float many = (float) Math.log1p(logCount) / 5 - 1;
        float[] bySize = bySize(all, known, areas, middle);
        var out = new float[which.length * COUNT];
        IntStream.range(0, which.length).parallel().forEach(n -> {
            var b = all.get(which[n]);
            float[] w = b.walls();
            int at = n * COUNT;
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
            int cx = Heights.Neighbours.square(w[0]);
            int cy = Heights.Neighbours.square(w[1]);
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
            float rule = log(near.median(w[0], w[1], 9, 9));
            out[at] = b.floors() > 0 ? log(b.floors() * Heights.FLOOR) : rule; // the network says how far this is off
            out[at + 1] = b.floors() > 0 ? 1 : 0;
            out[at + 2] = rule - 2.3f;
            out[at + 3] = middle - 2.3f;
            out[at + 4] = high - 2.3f;
            out[at + 5] = many;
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
            int type = b.kind() == null ? -1 : KINDS.indexOf(b.kind());
            if (type >= 0) {
                out[at + FIRST + 4 * KNOWN + USES.size() + type] = 1;
            }
        });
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
}
