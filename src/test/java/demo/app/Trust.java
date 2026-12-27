package demo.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * How far to believe the networks in one city. It hides a fifth of the heights that this city does have mapped, five times, and sees whether the
 * networks or the simple rule come closer. Heights that nobody has mapped are never looked at.
 *
 * @param plain
 *     how far to go from the rule to the network, 0 to 1, where floors are not known
 * @param floors
 *     the same, where they are
 */
record Trust(float plain, float floors) {

    private static final int FOLDS = 5;
    private static final float DOUBT = Float.parseFloat(System.getProperty("doubt", "30")); // as if so many heights had spoken for the network

    float mix(float rule, float network, boolean hasFloors) {
        return rule + (hasFloors ? floors : plain) * (network - rule);
    }

    /** @return the height for each row, by the mean of the logarithms */
    static float[] mean(List<Guesser> guessers, float[] rows) {
        var out = new float[rows.length / Features.COUNT];
        for (var guesser : guessers) {
            float[] said = guesser.guess(rows);
            for (int i = 0; i < out.length; i++) {
                out[i] += (float) Math.log(said[i]) / guessers.size();
            }
        }
        for (int i = 0; i < out.length; i++) {
            out[i] = (float) Math.exp(out[i]);
        }
        return out;
    }

    /** @param known heights, mapped or by floors; NaN where neither is known, or where it is hidden */
    static Trust of(List<Guesser> guessers, List<Building> all, float[] known) {
        var mapped = new ArrayList<Integer>();
        for (int i = 0; i < known.length; i++) {
            if (all.get(i).height() > 0 && known[i] == all.get(i).height()) {
                mapped.add(i);
            }
        }
        java.util.Collections.shuffle(mapped, new Random(3));
        var wrong = new double[2][11];
        for (int fold = 0; fold < FOLDS; fold++) {
            var rest = known.clone();
            var hidden = new ArrayList<Integer>();
            for (int i = fold; i < mapped.size() && hidden.size() < 2000; i += FOLDS) {
                hidden.add(mapped.get(i));
            }
            for (int i : hidden) {
                rest[i] = all.get(i).floors() > 0 ? all.get(i).base() + all.get(i).floors() * Heights.FLOOR : Float.NaN;
            }
            if (hidden.isEmpty()) {
                continue;
            }
            int[] which = hidden.stream().mapToInt(i -> i).toArray();
            float[] said = mean(guessers, Features.features(all, rest, which));
            var near = Heights.neighbours(all, rest);
            for (int n = 0; n < which.length; n++) {
                var b = all.get(which[n]);
                int f = b.floors() > 0 ? 1 : 0;
                float rule = f == 1 ? rest[which[n]] : near.median(b.walls()[0], b.walls()[1], 9, 9);
                for (int w = 0; w <= 10; w++) {
                    wrong[f][w] += Math.abs(rule + w / 10f * (said[n] - rule) - b.height());
                }
            }
        }
        return new Trust(best(wrong[0]), best(wrong[1]));
    }

    private static float best(double[] wrong) {
        int best = 10;
        for (int w = 9; w >= 0; w--) {
            if (wrong[w] + DOUBT * (10 - w) / 10 < wrong[best] + DOUBT * (10 - best) / 10) { // a metre for each
                best = w;
            }
        }
        return best / 10f;
    }
}
