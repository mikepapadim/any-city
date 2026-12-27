package demo.app;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;

import ai.beestream.jitnn.Grad;
import ai.beestream.jitnn.Tensor;
import ai.beestream.jitnn.io.StateDict;
import ai.beestream.jitnn.nn.Linear;
import ai.beestream.jitnn.nn.Module;

/** A small neural network, in jitNN, that guesses heights that nobody has mapped. It has learned from other cities. Belongs to the thread of the GPU. */
final class Guesser extends Module {

    static final int BATCH = 8192; // always as many, so that the GPU needs one plan only

    // tag::network[]
    private final Linear in = child(new Linear(Heights.FEATURES, 192, 1));
    private final Linear one = child(new Linear(192, 192, 2));
    private final Linear two = child(new Linear(192, 192, 3));
    private final Linear three = child(new Linear(192, 192, 4));
    private final Linear out = child(new Linear(192, 2, 5));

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
        int count = features.length / Heights.FEATURES;
        var heights = new float[count];
        var batch = new float[BATCH * Heights.FEATURES];
        for (int from = 0; from < count; from += BATCH) {
            int size = Math.min(BATCH, count - from);
            Arrays.fill(batch, 0);
            System.arraycopy(features, from * Heights.FEATURES, batch, 0, size * Heights.FEATURES);
            float[] said = Grad.inference(() -> forward(Tensor.of(batch, BATCH, Heights.FEATURES))).toFloatArray();
            for (int i = 0; i < size; i++) {
                heights[from + i] = (float) Math.clamp(Math.exp(said[2 * i]), 2, 400);
            }
        }
        return heights;
    }

    /** With what it has learned, or null if that is not there. */
    static Guesser trained() throws IOException {
        Path file = Files.createTempFile("heights", ".safetensors");
        try (var in = Guesser.class.getResourceAsStream("/heights.safetensors")) {
            if (in == null) {
                return null;
            }
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            var guesser = new Guesser();
            guesser.train(false);
            var state = StateDict.load(file);
            var parameters = guesser.parameters();
            for (int i = 0; i < parameters.size(); i++) {
                parameters.get(i).copyFrom(state.tensor("weights." + i).toFloatArray());
            }
            return guesser;
        } finally {
            Files.delete(file);
        }
    }

    void save(Path file) throws IOException {
        List<float[]> values = parameters().stream().map(Tensor::toFloatArray).toList();
        var state = new StateDict();
        for (int i = 0; i < values.size(); i++) {
            state.put("weights." + i, Tensor.of(values.get(i), parameters().get(i).shape().dims()));
        }
        state.save(file);
    }
}
