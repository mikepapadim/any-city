package demo.app;

import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

/** How high each building is: as mapped, or by its floors, or guessed. */
final class Heights {

    static final float FLOOR = 3.2f; // metres
    private static final int NEAR = 9;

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

    /** What the networks say of all that is not mapped, as far as they can be trusted in this city. Parts of buildings keep to the simple rule. */
    static Known learned(List<Building> all, UnaryOperator<float[]> networks) {
        var simple = simple(all);
        int[] whole = IntStream.range(0, all.size()).filter(i -> all.get(i).role() != Building.PART).toArray();
        var buildings = IntStream.of(whole).mapToObj(all::get).toList();
        float[] known = known(buildings).heights;
        int[] which = IntStream.range(0, whole.length).filter(n -> simple.sources[whole[n]] != City.MAPPED).toArray();
        if (which.length == 0) {
            return simple;
        }
        var trust = Trust.of(networks, buildings, known);
        float[] said = networks.apply(Features.features(buildings, known, which));
        for (int n = 0; n < which.length; n++) {
            int i = whole[which[n]];
            simple.heights[i] = trust.mix(simple.heights[i], said[n], simple.sources[i] == City.FLOORS);
        }
        return simple;
    }

    static Neighbours neighbours(List<Building> all, float[] heights) {
        var near = new Neighbours();
        for (int i = 0; i < heights.length; i++) {
            var b = all.get(i);
            if (b.role() != Building.PART && !Float.isNaN(heights[i])) {
                near.add(b.walls()[0], b.walls()[1], heights[i], (float) Math.log(Math.max(Shapes.area(b.walls()), 0.5f)));
            }
        }
        return near;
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
