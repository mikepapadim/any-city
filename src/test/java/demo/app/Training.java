package demo.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import ai.beestream.jitnn.JitnnRuntime;
import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.nn.optim.Adam;
import ai.beestream.jitnn.nn.optim.LRScheduler;
import dev.hardwood.InputFile;

/**
 * Teaches the {@link Guesser}, with the cities in the cache: {@code Training <steps> [test]}. It hides most of the mapped heights of a city, and
 * the network has to find them. The cities in TEST are never learned from, and were chosen before the first try.
 */
final class Training {

    static final List<String> TEST = List.of("Athens,GR", "Paris", "Tokyo", "Manchester,GB", "Chicago", "Amsterdam", "Vienna", "Sydney");
    private static final List<String> TUNE = List.of("Munich", "Toronto", "Philadelphia", "Milan");
    private static final int BATCH = 4096;
    private static final float STRETCH = Float.parseFloat(System.getProperty("stretch", "0.15"));
    private static final float NOISE = Float.parseFloat(System.getProperty("noise", "0.3"));
    private static final float WEIGHT = Float.parseFloat(System.getProperty("weight", "0.05"));

    private static final float[] CHANCE = new float[1 << 20]; // as many random numbers as are needed, made once

    static {
        var random = new Random(2);
        for (int i = 0; i < CHANCE.length; i++) {
            CHANCE[i] = (float) random.nextGaussian();
        }
    }

    /** @param rows features, @param truth heights */
    private record Task(String city, float[] rows, float[] truth, boolean[] floors, float[] rule) {
    }

    public static void main(String[] args) throws Exception {
        int steps = Integer.parseInt(args[0]);
        boolean test = args.length > 1;
        long start = System.nanoTime();
        String release = new Overture().release().name();
        var folder = Store.file(release, 0, 0).getParent();
        var held = new ArrayList<String>();
        for (String name : IntStream.range(0, 12).mapToObj(i -> i < 8 ? TEST.get(i) : TUNE.get(i - 8)).toList()) {
            var place = Fetch.place(name);
            held.add(Store.file(release, place.lon(), place.lat()).getFileName().toString());
        }
        List<Path> files;
        try (var list = Files.list(folder)) {
            files = list.filter(f -> f.toString().endsWith(".parquet") && !held.contains(f.getFileName().toString())).sorted().toList();
        }
        System.out.println(files.size() + " cities to learn from");
        var learn = files.parallelStream().flatMap(file -> IntStream.range(0, 5).mapToObj(i -> task(file.toString(), file, 100 + i, 0, 5000))).toList();
        int rows = learn.stream().mapToInt(t -> t.truth.length).sum();
        System.out.printf("%d buildings to learn from, after %.1f s%n", rows, (System.nanoTime() - start) / 1e9);

        var guesser = new Guesser();
        var optimizer = Adam.adamW(guesser.parameters(), 2e-3f, WEIGHT);
        var rate = LRScheduler.warmupCosine(optimizer, 100, steps, 0.02f);
        var random = new Random(1);
        double sum = 0;
        for (int step = 1; step <= steps; step++) {
            var x = new float[BATCH * Heights.FEATURES];
            var y = new float[BATCH];
            for (int i = 0; i < BATCH; i++) {
                var task = learn.get(random.nextInt(learn.size())); // each city as often as any other
                int row = random.nextInt(task.truth.length);
                System.arraycopy(task.rows, row * Heights.FEATURES, x, i * Heights.FEATURES, Heights.FEATURES);
                y[i] = (float) Math.log(task.truth[row]);
                int at = i * Heights.FEATURES;
                if (!task.floors[row] && STRETCH > 0) {
                    float by = (float) random.nextGaussian() * STRETCH;
                    Heights.stretch(x, at, by);
                    y[i] += by;
                }
                for (int j = 2; NOISE > 0 && j < Heights.FEATURES; j++) {
                    x[at + j] = random.nextFloat() < NOISE / 2 ? 0 : x[at + j] + CHANCE[random.nextInt(CHANCE.length)] * NOISE;
                }
            }
            Tensor said = guesser.forward(Tensor.of(x, BATCH, Heights.FEATURES));
            Tensor truth = Tensor.of(y, BATCH, 1);
            Tensor height = said.narrow(1, 0, 1).clamp(-1, 7);
            Tensor unsure = said.narrow(1, 1, 1);
            Tensor off = height.sub(truth).abs();
            Tensor metres = height.exp().sub(truth.exp()).abs().mean();
            Tensor loss = off.mul(unsure.neg().exp()).add(unsure).mean().add(metres.mul(Float.parseFloat(System.getProperty("metres", "0.15"))));
            loss.backward();
            optimizer.clipGradNorm(1f);
            optimizer.step();
            JitnnRuntime.sync(loss);
            sum += loss.item();
            optimizer.zeroGrad();
            rate.step();
            if (step % 500 == 0) {
                System.out.printf("step %d: loss %.4f, %.0f s%n", step, sum / 500, (System.nanoTime() - start) / 1e9);
                sum = 0;
                if (step % 1500 == 0) {
                    guesser.train(false);
                    report("tune", TUNE, release, guesser);
                    guesser.train(true);
                }
            }
        }
        guesser.train(false);
        guesser.save(Path.of(System.getProperty("out", "target/heights.safetensors")));
        report("tune", TUNE, release, guesser);
        if (test) {
            report("TEST", TEST, release, guesser);
        }
        System.exit(0);
    }

    /** How far off the rule and the network are, in cities that were not learned from. */
    private static void report(String title, List<String> cities, String release, Guesser guesser) {
        double ruleSum = 0;
        double netSum = 0;
        for (String name : cities) {
            var place = Fetch.place(name);
            var task = task(name, Store.file(release, place.lon(), place.lat()), 7, 0.05, Integer.MAX_VALUE);
            float[] said = guesser.guess(task.rows);
            var wrong = new double[2][2];
            var count = new int[2];
            for (int i = 0; i < said.length; i++) {
                int f = task.floors[i] ? 1 : 0;
                count[f]++;
                wrong[f][0] += Math.abs(task.rule[i] - task.truth[i]);
                wrong[f][1] += Math.abs(said[i] - task.truth[i]);
            }
            double rule = (wrong[0][0] + wrong[1][0]) / said.length;
            double net = (wrong[0][1] + wrong[1][1]) / said.length;
            ruleSum += rule / cities.size();
            netSum += net / cities.size();
            System.out.printf("%s %-14s %6d hidden: rule %5.2f m, network %5.2f m (%+.0f %%) | without floors %5.2f, %5.2f | with floors (%d) %5.2f, %5.2f%n", title, name, said.length, rule, net,
                    100 * (net / rule - 1), wrong[0][0] / count[0], wrong[0][1] / count[0], count[1], wrong[1][0] / count[1], wrong[1][1] / count[1]);
        }
        System.out.printf("%s mean of the cities: rule %.2f m, network %.2f m, %+.1f %%%n", title, ruleSum, netSum, 100 * (netSum / ruleSum - 1));
    }

    /**
     * Hides mapped heights.
     *
     * @param share
     *     of all buildings that stay known by their height, at most half of those that are; 0 for a random share
     */
    private static Task task(String name, Path file, int seed, double share, int most) {
        try {
            var random = new Random(31L * file.getFileName().toString().hashCode() + seed);
            var all = Store.read(InputFile.of(file)).stream().filter(b -> b.role() != Building.PART).toList();
            var known = Heights.known(all).heights();
            var mapped = new ArrayList<Integer>(IntStream.range(0, all.size()).filter(i -> all.get(i).height() > 0 && all.get(i).height() < 600).boxed().toList());
            java.util.Collections.shuffle(mapped, random);
            double part = share > 0 ? share : Math.exp(Math.log(0.002) + random.nextDouble() * Math.log(0.3 / 0.002));
            int stay = (int) Math.min(mapped.size() / 2, part * all.size());
            var hidden = mapped.subList(stay, mapped.size());
            for (int i : hidden) {
                var b = all.get(i);
                known[i] = b.floors() > 0 ? b.base() + b.floors() * Heights.FLOOR : Float.NaN;
            }
            int[] which = hidden.stream().limit(most).mapToInt(i -> i).toArray();
            var near = Heights.neighbours(all, known);
            var truth = new float[which.length];
            var rule = new float[which.length];
            var floors = new boolean[which.length];
            for (int i = 0; i < which.length; i++) {
                var b = all.get(which[i]);
                truth[i] = b.height();
                floors[i] = b.floors() > 0;
                rule[i] = floors[i] ? known[which[i]] : near.median(b.walls()[0], b.walls()[1], 9, 9);
            }
            return new Task(name, Heights.features(all, known, which), truth, floors, rule);
        } catch (Exception e) {
            throw new IllegalStateException(name, e);
        }
    }
}
