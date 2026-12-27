package demo.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import ai.beestream.jitnn.Grad;
import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.io.StateDict;
import ai.beestream.jitnn.nn.Linear;
import ai.beestream.jitnn.nn.Module;

/**
 * A small neural network, in jitNN, that guesses heights that nobody has mapped. It has learned from other cities; three of them are asked together.
 * Belongs to the thread of the GPU. How well it guesses is in docs/height-network.md.
 */
final class Guesser extends Module {

    static final int BATCH = 8192; // always as many, so that the GPU needs one plan only

    // tag::network[]
    private final Linear in;
    private final Linear one;
    private final Linear two;
    private final Linear three;
    private final Linear out;

    Guesser(int seed) {
        in = child(new Linear(Features.COUNT, 192, 10 * seed + 1));
        one = child(new Linear(192, 192, 10 * seed + 2));
        two = child(new Linear(192, 192, 10 * seed + 3));
        three = child(new Linear(192, 192, 10 * seed + 4));
        out = child(new Linear(192, 2, 10 * seed + 5));
    }

    /** @return for each building the logarithm of its height, and of how far off that may be */
    @Override
    public Tensor forward(Tensor buildings) {
        Tensor x = in.forward(buildings).silu();
        x = x.add(one.forward(x).silu());
        x = x.add(two.forward(x).silu());
        x = x.add(three.forward(x).silu());
        Tensor said = out.forward(x);
        Tensor rule = buildings.narrow(1, 0, 1); // what a simple rule says; the network corrects it
        return Tensor.cat(1, rule.add(said.narrow(1, 0, 1)), said.narrow(1, 1, 1).clamp(-4, 3));
    }
    // end::network[]

    /** @return the height for each row of features */
    float[] guess(float[] features) {
        int count = features.length / Features.COUNT;
        var heights = new float[count];
        var batch = new float[BATCH * Features.COUNT];
        for (int from = 0; from < count; from += BATCH) {
            int size = Math.min(BATCH, count - from);
            Arrays.fill(batch, 0);
            System.arraycopy(features, from * Features.COUNT, batch, 0, size * Features.COUNT);
            float[] said = Grad.inference(() -> forward(Tensor.of(batch, BATCH, Features.COUNT))).toFloatArray();
            for (int i = 0; i < size; i++) {
                heights[from + i] = (float) Math.clamp(Math.exp(said[2 * i]), 2, 400);
            }
        }
        return heights;
    }

    /** The networks that are part of the demo. */
    static List<Guesser> trained() throws IOException {
        Path file = Files.createTempFile("heights", ".safetensors");
        try (var in = Guesser.class.getResourceAsStream("/heights.safetensors")) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            return load(file);
        } finally {
            Files.delete(file);
        }
    }

    static List<Guesser> load(Path file) throws IOException {
        var state = StateDict.load(file);
        var all = new ArrayList<Guesser>();
        while (state.hasTensor(all.size() + ".0")) {
            var guesser = new Guesser(0);
            guesser.train(false);
            var parameters = guesser.parameters();
            for (int i = 0; i < parameters.size(); i++) {
                parameters.get(i).copyFrom(state.tensor(all.size() + "." + i).toFloatArray());
            }
            all.add(guesser);
        }
        return all;
    }

    static void save(List<Guesser> all, Path file) throws IOException {
        var state = new StateDict();
        for (int n = 0; n < all.size(); n++) {
            var parameters = all.get(n).parameters();
            for (int i = 0; i < parameters.size(); i++) {
                state.put(n + "." + i, Tensor.of(parameters.get(i).toFloatArray(), parameters.get(i).shape().dims()));
            }
        }
        state.save(file);
    }

    /** @return the height for each row, by the mean of the logarithms */
    static float[] together(List<Guesser> guessers, float[] rows) {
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
}
