package demo.app;

import java.util.Arrays;
import java.util.List;

/** How high each building is: as mapped, or by its floors, or guessed. */
final class Heights {

    static final float FLOOR = 3.2f; // metres
    private static final int NEAR = 9;

    /** @param sources one of {@link City#MAPPED}, {@link City#FLOORS}, {@link City#GUESSED} */
    record Known(float[] heights, byte[] sources) {
    }

    private Heights() {
    }

    /** Mapped heights and floors; what is left has the median of the nearest that are known. */
    static Known simple(List<Building> all) {
        int n = all.size();
        var heights = new float[n];
        var sources = new byte[n];
        var near = new Neighbours();
        for (int i = 0; i < n; i++) {
            var b = all.get(i);
            if (b.height() > 0) { // false for NaN
                heights[i] = b.height();
                sources[i] = City.MAPPED;
            } else if (b.floors() > 0) {
                heights[i] = b.base() + b.floors() * FLOOR;
                sources[i] = City.FLOORS;
            } else {
                sources[i] = City.GUESSED;
                continue;
            }
            if (b.role() != Building.PART) {
                near.add(b.walls()[0], b.walls()[1], heights[i]);
            }
        }
        for (int i = 0; i < n; i++) {
            if (sources[i] == City.GUESSED) {
                var b = all.get(i);
                heights[i] = Math.min(near.median(b.walls()[0], b.walls()[1], NEAR, 9), 3 + 1.2f * (float) Math.sqrt(Shapes.area(b.walls())) * 2);
            }
        }
        return new Known(heights, sources);
    }

    /** Finds the nearest buildings with a known height, by squares of 100 metres. */
    static final class Neighbours {

        private static final int SIDE = 64;
        private static final float SQUARE = 100;
        private final float[][] squares = new float[SIDE * SIDE][];
        private final int[] counts = new int[SIDE * SIDE];

        void add(float x, float y, float height) {
            int s = square(y) * SIDE + square(x);
            if (squares[s] == null) {
                squares[s] = new float[24];
            } else if (squares[s].length == 3 * counts[s]) {
                squares[s] = Arrays.copyOf(squares[s], 2 * squares[s].length);
            }
            int at = 3 * counts[s]++;
            squares[s][at] = x;
            squares[s][at + 1] = y;
            squares[s][at + 2] = height;
        }

        /** The heights of the nearest, and how far they are: distance, height, distance, height... Fewer if there are not so many within 700 metres. */
        float[] nearest(float x, float y, int count, float notCloserThan) {
            var best = new float[2 * count];
            int found = 0;
            int cx = square(x);
            int cy = square(y);
            for (int ring = 0; ring <= 7; ring++) {
                if (found == count && best[2 * count - 2] <= (ring - 1) * SQUARE) {
                    break;
                }
                for (int sy = Math.max(cy - ring, 0); sy <= Math.min(cy + ring, SIDE - 1); sy++) {
                    for (int sx = Math.max(cx - ring, 0); sx <= Math.min(cx + ring, SIDE - 1); sx++) {
                        if (Math.max(Math.abs(sx - cx), Math.abs(sy - cy)) != ring) {
                            continue;
                        }
                        int s = sy * SIDE + sx;
                        for (int i = 0; i < counts[s]; i++) {
                            float dx = squares[s][3 * i] - x;
                            float dy = squares[s][3 * i + 1] - y;
                            float far = (float) Math.sqrt(dx * dx + dy * dy);
                            if (far < notCloserThan || found == count && far >= best[2 * count - 2]) {
                                continue;
                            }
                            int at = found < count ? found++ : count - 1;
                            while (at > 0 && best[2 * at - 2] > far) {
                                best[2 * at] = best[2 * at - 2];
                                best[2 * at + 1] = best[2 * at - 1];
                                at--;
                            }
                            best[2 * at] = far;
                            best[2 * at + 1] = squares[s][3 * i + 2];
                        }
                    }
                }
            }
            return found == count ? best : Arrays.copyOf(best, 2 * found);
        }

        float median(float x, float y, int count, float otherwise) {
            float[] near = nearest(x, y, count, 0);
            if (near.length == 0) {
                return otherwise;
            }
            var heights = new float[near.length / 2];
            for (int i = 0; i < heights.length; i++) {
                heights[i] = near[2 * i + 1];
            }
            Arrays.sort(heights);
            return heights[heights.length / 2];
        }

        private static int square(float metres) {
            return Math.clamp((int) ((metres + SIDE * SQUARE / 2) / SQUARE), 0, SIDE - 1);
        }
    }
}
