package demo.app;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.UnaryOperator;

import dev.hardwood.InputFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** In the city that is part of the demo, with nine of ten mapped heights taken away. */
class HeightsTest {

    private static List<Building> truth;
    private static final List<Building> HIDDEN = new ArrayList<>();

    @BeforeAll
    static void hide() throws Exception {
        try (var in = HeightsTest.class.getResourceAsStream("/first.parquet")) {
            truth = Store.read(InputFile.of(ByteBuffer.wrap(in.readAllBytes()))).stream().filter(b -> b.role() != Building.PART && b.height() > 0).toList();
        }
        var random = new Random(5);
        for (var b : truth) {
            HIDDEN.add(random.nextInt(10) == 0 ? b : new Building(b.walls(), Float.NaN, b.base(), b.floors(), b.kind(), b.use(), b.role()));
        }
    }

    private static double off(Heights.Known said) {
        double sum = 0;
        for (int i = 0; i < truth.size(); i++) {
            sum += Math.abs(said.heights()[i] - truth.get(i).height()) / truth.size();
        }
        return sum;
    }

    @Test
    void nonsenseIsNotTrusted() {
        UnaryOperator<float[]> nonsense = rows -> {
            var out = new float[rows.length / Features.COUNT];
            java.util.Arrays.fill(out, 300);
            return out;
        };
        assertArrayEquals(Heights.simple(HIDDEN).heights(), Heights.learned(HIDDEN, nonsense).heights());
    }

    @Test
    void mappedHeightsStay() {
        var said = Heights.learned(HIDDEN, rows -> new float[rows.length / Features.COUNT]);
        for (int i = 0; i < HIDDEN.size(); i++) {
            if (HIDDEN.get(i).height() > 0) {
                assertEquals(HIDDEN.get(i).height(), said.heights()[i]);
            }
        }
    }

    @Test
    @Tag("gpu")
    void theNetworksAreBetterThanTheRule() throws Exception {
        System.setProperty("jitnn.backend", "tornado");
        var guessers = Guesser.trained();
        assertEquals(3, guessers.size());
        double rule = off(Heights.simple(HIDDEN));
        double networks = off(Heights.learned(HIDDEN, rows -> Guesser.together(guessers, rows)));
        assertTrue(networks < 0.95 * rule, networks + " m, and the rule " + rule + " m");
    }
}
