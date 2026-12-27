package demo.app;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import javax.imageio.ImageIO;

import uk.ac.manchester.tornado.api.options.RuntimeFlags;
import uk.ac.manchester.tornado.api.runtime.TornadoRuntimeProvider;

/** Without a page: reads cities, takes a picture of each, and says how long it took. {@code Spike <folder> <name> <lon> <lat> ...} */
final class Spike {

    public static void main(String[] args) throws Exception {
        var overture = new Overture();
        long start = System.nanoTime();
        var release = overture.release();
        System.out.printf("release %s, %d files, %.1f GB, index in %.2f s%n", release.name(), release.parts().size(), release.bytes() / 1e9, (System.nanoTime() - start) / 1e9);
        boolean gpu = !Boolean.getBoolean("read");
        City city = gpu ? new City() : null;
        Eye eye = null;
        for (int a = 1; a + 2 < args.length; a += 3) {
            var all = new ArrayList<Building>();
            start = System.nanoTime();
            var firstAt = new long[1];
            long began = start;
            var tally = overture.read(Double.parseDouble(args[a + 1]), Double.parseDouble(args[a + 2]), batch -> {
                if (firstAt[0] == 0) {
                    firstAt[0] = System.nanoTime() - began;
                }
                all.addAll(batch);
            });
            double seconds = (System.nanoTime() - start) / 1e9;
            double sum = all.stream().filter(b -> !Float.isNaN(b.height())).mapToDouble(Building::height).sum();
            long known = all.stream().filter(b -> !Float.isNaN(b.height())).count();
            System.out.printf("%s: %d buildings, %d broken, heights %d sum %.1f, %d walls, %.1f MB, first after %.2f s, all %.2f s%n", args[a], tally.buildings(), tally.broken(), known, sum,
                    all.stream().mapToLong(b -> b.walls().length / 4).sum(), tally.bytes() / 1e6, firstAt[0] / 1e9, seconds);
            if (!gpu) {
                continue;
            }
            var heights = new float[all.size()];
            var sources = new byte[all.size()];
            for (int i = 0; i < heights.length; i++) {
                var b = all.get(i);
                sources[i] = (byte) (!Float.isNaN(b.height()) ? City.MAPPED : b.floors() > 0 ? City.FLOORS : City.GUESSED);
                heights[i] = sources[i] == City.MAPPED ? b.height() : sources[i] == City.FLOORS ? b.floors() * 3.2f : 9;
            }
            start = System.nanoTime();
            var plan = new City.Plan(all, heights, sources, new float[heights.length], 0, 0);
            System.out.printf("  built in %.2f s, %d blocks, %d left out, top %.0f m%n", (System.nanoTime() - start) / 1e9, plan.blockCount, plan.left, plan.top);
            city.show(plan);
            if (eye == null) {
                TornadoRuntimeProvider.setProperty(RuntimeFlags.DEVICE_MEMORY, 1200L << 20);
                eye = new Eye(city);
            }
            start = System.nanoTime();
            eye.load();
            System.out.printf("  on the GPU in %.2f s%n", (System.nanoTime() - start) / 1e9);
            eye.view.set(Rays.TOP, plan.top);
            eye.view.set(Rays.NOW, 100);
            eye.view.set(Rays.JITTER, 1);
            eye.view.set(Rays.KEEP, 128);
            int shot = 0;
            for (float[] light : new float[][] {{14, 250}, {50, 180}, {-6, 290}}) {
                Sun.shine(eye, light[0], light[1]);
                Eye.stand(eye.view, -900, -1500, 620, 0, 0, 60, 0.75f);
                int frames = 90;
                var times = new double[frames];
                for (int i = 0; i < frames; i++) {
                    eye.view.set(Rays.FRAME, i);
                    eye.view.set(Rays.KEEP, i == 0 ? 0 : 128);
                    eye.view.set(Rays.STILL, Math.max(0, i - 12));
                    start = System.nanoTime();
                    eye.look();
                    times[i] = (System.nanoTime() - start) / 1e6;
                }
                double firstFrame = times[0];
                Arrays.sort(times);
                System.out.printf("  %s, sun at %.0f: first frame %.0f ms, median %.1f ms, 95 %% below %.1f ms%n", eye.device(), light[0], firstFrame, times[frames / 2], times[frames * 95 / 100]);
                var image = new BufferedImage(Eye.WIDTH, Eye.HEIGHT, BufferedImage.TYPE_INT_RGB);
                for (int i = 0; i < Eye.WIDTH * Eye.HEIGHT; i++) {
                    int c = eye.picture.get(i);
                    image.setRGB(i % Eye.WIDTH, i / Eye.WIDTH, (c & 0xff) << 16 | c & 0xff00 | c >> 16 & 0xff);
                }
                ImageIO.write(image, "png", new File(args[0], args[a] + shot++ + ".png"));
            }
        }
        if (eye != null) {
            eye.close();
        }
        System.exit(0);
    }
}
