package demo.app;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import ai.beestream.jitnn.JitnnRuntime;
import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.nn.optim.Adam;
import ai.beestream.jitnn.nn.optim.LRScheduler;
import dev.hardwood.InputFile;

/**
 * Teaches the {@link Guesser}, with the cities in the cache: {@code Training <steps> <seed> <file>}. It hides most of the mapped heights of a city,
 * and the network has to find them. {@code Training judge tune|test|join <file> ...} judges the mean of some networks, or puts them into the demo.
 * The cities in TEST are never learned from, and were chosen before the first try of the second round.
 */
final class Training {

    static final List<String> TEST = List.of("Bursa,TR", "Marseille,FR", "Kawasaki,JP", "Leeds,GB", "Denver,US", "The Hague,NL", "Graz,AT", "Brisbane,AU");
    private static final List<String> TUNE = List.of("Munich", "Toronto", "Philadelphia", "Milan", "Athens,GR", "Paris", "Tokyo", "Manchester,GB", "Chicago", "Amsterdam", "Vienna", "Sydney");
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
    private record Task(String city, float[] rows, float[] truth, boolean[] floors, float[] rule, List<Building> all, float[] known) {
    }

    public static void main(String[] args) throws Exception {
        String release = new Overture().release().name();
        if (args[0].equals("judge")) {
            boolean test = args[1].equals("test");
            var guessers = new ArrayList<Guesser>();
            for (int i = 2; i < args.length; i++) {
                guessers.addAll(Guesser.load(Path.of(args[i])));
            }
            if (args[1].equals("join")) { // into the file of the demo
                Guesser.save(guessers, Path.of("src/main/resources/heights.safetensors"));
                System.exit(0);
            }
            report(args[1], test ? TEST : TUNE, release, guessers);
            System.exit(0);
        }
        int steps = Integer.parseInt(args[0]);
        int seed = Integer.parseInt(args[1]);
        long start = System.nanoTime();
        var folder = Store.file(release, 0, 0).getParent();
        var held = new ArrayList<String>();
        for (String name : Stream.concat(TEST.stream(), TUNE.stream()).toList()) {
            var place = Fetch.place(name);
            held.add(Store.file(release, place.lon(), place.lat()).getFileName().toString());
        }
        List<Path> files;
        try (var list = Files.list(folder)) {
            files = list.filter(f -> f.toString().endsWith(".parquet") && !held.contains(f.getFileName().toString())).sorted().toList();
        }
        System.out.println(files.size() + " cities to learn from");
        var learn = files.parallelStream().flatMap(file -> IntStream.range(0, 5).mapToObj(i -> task(file.toString(), file, 100 + i, 0, 5000)).filter(t -> t.truth.length >= 50)).toList();
        var upTo = new double[learn.size()]; // a city with four times the heights is asked twice as often
        for (int i = 0; i < upTo.length; i++) {
            upTo[i] = (i == 0 ? 0 : upTo[i - 1]) + Math.sqrt(learn.get(i).truth.length);
        }
        int rows = learn.stream().mapToInt(t -> t.truth.length).sum();
        System.out.printf("%d buildings in %d tasks to learn from, after %.1f s%n", rows, learn.size(), (System.nanoTime() - start) / 1e9);

        var guesser = new Guesser(seed);
        var optimizer = Adam.adamW(guesser.parameters(), 2e-3f, WEIGHT);
        var rate = LRScheduler.warmupCosine(optimizer, 100, steps, 0.02f);
        var random = new Random(seed);
        double sum = 0;
        for (int step = 1; step <= steps; step++) {
            var x = new float[BATCH * Features.COUNT];
            var y = new float[BATCH];
            for (int i = 0; i < BATCH; i++) {
                int drawn = Arrays.binarySearch(upTo, random.nextDouble() * upTo[upTo.length - 1]);
                var task = learn.get(drawn < 0 ? Math.min(-drawn - 1, upTo.length - 1) : drawn);
                int row = random.nextInt(task.truth.length);
                System.arraycopy(task.rows, row * Features.COUNT, x, i * Features.COUNT, Features.COUNT);
                y[i] = (float) Math.log(task.truth[row]);
                int at = i * Features.COUNT;
                if (!task.floors[row] && STRETCH > 0) {
                    float by = (float) random.nextGaussian() * STRETCH;
                    Features.stretch(x, at, by);
                    y[i] += by;
                }
                for (int j = 2; NOISE > 0 && j < Features.COUNT; j++) {
                    x[at + j] = random.nextFloat() < NOISE / 2 ? 0 : x[at + j] + CHANCE[random.nextInt(CHANCE.length)] * NOISE;
                }
            }
            Tensor said = guesser.forward(Tensor.of(x, BATCH, Features.COUNT));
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
            }
        }
        guesser.train(false);
        Guesser.save(List.of(guesser), Path.of(args[2]));
        report("tune", TUNE, release, List.of(guesser));
        System.exit(0);
    }

    /** How far off the rule is, the networks are, and the networks trusted as far as each city allows, in cities that were not learned from. */
    private static void report(String title, List<String> cities, String release, List<Guesser> guessers) {
        var sum = new double[3];
        for (String name : cities) {
            var place = Fetch.place(name);
            var task = task(name, Store.file(release, place.lon(), place.lat()), 7, 0.05, Integer.MAX_VALUE);
            float[] said = Guesser.together(guessers, task.rows);
            var trust = Trust.of(rows -> Guesser.together(guessers, rows), task.all, task.known);
            var off = new double[3];
            for (int i = 0; i < said.length; i++) {
                off[0] += Math.abs(task.rule[i] - task.truth[i]) / said.length;
                off[1] += Math.abs(said[i] - task.truth[i]) / said.length;
                off[2] += Math.abs(trust.mix(task.rule[i], said[i], task.floors[i]) - task.truth[i]) / said.length;
            }
            for (int k = 0; k < 3; k++) {
                sum[k] += off[k] / cities.size();
            }
            System.out.printf("%s %-14s %6d hidden: rule %5.2f m, network %5.2f m (%+.0f %%), with trust %5.2f m (%+.0f %%), %s%n", title, name, said.length, off[0], off[1], 100 * (off[1] / off[0] - 1), off[2],
                    100 * (off[2] / off[0] - 1), trust);
        }
        System.out.printf("%s mean of the cities: rule %.2f m, network %.2f m, %+.1f %%, with trust %.2f m, %+.1f %%%n", title, sum[0], sum[1], 100 * (sum[1] / sum[0] - 1), sum[2], 100 * (sum[2] / sum[0] - 1));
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
            return new Task(name, Features.features(all, known, which), truth, floors, rule, all, known);
        } catch (Exception e) {
            throw new IllegalStateException(name, e);
        }
    }
}
