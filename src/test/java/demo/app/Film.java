package demo.app;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.List;

import dev.hardwood.InputFile;
import uk.ac.manchester.tornado.api.options.RuntimeFlags;
import uk.ac.manchester.tornado.api.runtime.TornadoRuntimeProvider;

/**
 * A flight through a city of the cache, or "first", as a film, with the kernels of the demo: {@code Film <city> <out.mp4> <seconds> <grow> <from> <to>}. From and to are
 * x,y,distance,compass,pitch,day,hour. Not at the speed of the demo: each picture gets several looks. {@code -Deye.scale=3} makes it 4K.
 */
final class Film {

    private static final int FPS = 30;
    private static final int LOOKS = 3;

    public static void main(String[] args) throws Exception {
        TornadoRuntimeProvider.setProperty(RuntimeFlags.DEVICE_MEMORY, 3L << 30);
        List<Building> all;
        double lat = 40.75;
        double lon = -73.985;
        if (args[0].equals("first")) {
            try (var in = Film.class.getResourceAsStream("/first.parquet")) {
                all = Store.read(InputFile.of(ByteBuffer.wrap(in.readAllBytes())));
            }
        } else {
            String[] place = args[0].split(",");
            lon = Double.parseDouble(place[0]);
            lat = Double.parseDouble(place[1]);
            all = Store.read(InputFile.of(Store.file(new Overture().release().name(), lon, lat)));
        }
        boolean grow = args[3].equals("true");
        var born = new float[all.size()];
        for (int i = 0; i < born.length; i++) {
            float[] w = all.get(i).walls();
            born[i] = grow ? 0.4f + (float) Math.hypot(w[0], w[1]) / 900 : -100;
        }
        System.setProperty("jitnn.backend", "tornado");
        var guessers = args[0].equals("first") ? List.<Guesser>of() : Guesser.trained(); // as the demo does it
        var known = guessers.isEmpty() ? Heights.simple(all) : Heights.learned(all, rows -> Guesser.together(guessers, rows));
        var plan = new City.Plan(all, known.heights(), known.sources(), born, lon, lat);
        var city = new City();
        city.show(plan);
        double[] from = numbers(args[4]);
        double[] to = numbers(args[5]);
        int frames = (int) (Double.parseDouble(args[2]) * FPS);
        String size = Eye.WIDTH + "x" + Eye.HEIGHT;
        boolean still = args[1].endsWith(".png");
        var command = still
                ? List.of("ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", size, "-i", "-", "-frames:v", "1", args[1])
                : List.of("ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgba", "-s", size, "-r", "" + FPS, "-i", "-", "-c:v", "libx264", "-preset", "veryfast", "-crf", "17", "-pix_fmt", "yuv420p", args[1]);
        var ffmpeg = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        long start = System.nanoTime();
        try (var eye = new Eye(city); var out = ffmpeg.getOutputStream()) {
            eye.load();
            eye.view.set(Rays.TOP, plan.top);
            var bytes = ByteBuffer.allocate(4 * Eye.WIDTH * Eye.HEIGHT).order(ByteOrder.LITTLE_ENDIAN);
            int looks = still ? 400 : LOOKS;
            int count = 0;
            for (int f = 0; f < (still ? 1 : frames); f++) {
                double part = still ? 0 : f / (double) (frames - 1);
                double soft = part * part * (3 - 2 * part);
                var v = new double[7];
                for (int i = 0; i < 7; i++) {
                    v[i] = from[i] + (to[i] - from[i]) * (i == 6 ? part : soft);
                }
                double pitch = Math.toRadians(v[4]);
                double compass = Math.toRadians(v[3]);
                double flat = v[2] * Math.cos(pitch);
                Eye.stand(eye.view, (float) (v[0] - flat * Math.sin(compass)), (float) (v[1] - flat * Math.cos(compass)), (float) (30 + v[2] * Math.sin(pitch)), (float) v[0], (float) v[1], 30, 0.72f);
                var sun = Sun.at(lat, (int) v[5], v[6]);
                Sun.shine(eye, sun.height(), sun.compass());
                eye.view.set(Rays.NOW, still ? 1000 : f / (float) FPS);
                eye.view.set(Rays.KEEP, still ? 400 : 24);
                for (int i = 0; i < (f == 0 ? Math.max(looks, 20) : looks); i++) {
                    eye.view.set(Rays.JITTER, still && i > 1 ? 1 : 0);
                    eye.view.set(Rays.STILL, still ? Math.max(i - 6, 0) : 0);
                    eye.view.set(Rays.FRAME, count++ & 0xffff);
                    eye.look();
                }
                bytes.asIntBuffer().put(eye.picture.toHeapArray());
                out.write(bytes.array());
            }
        }
        System.out.printf("%s: %d, %s in %.0f s%n", Path.of(args[1]).getFileName(), ffmpeg.waitFor(), size, (System.nanoTime() - start) / 1e9);
        System.exit(0);
    }

    private static double[] numbers(String text) {
        return List.of(text.split(",")).stream().mapToDouble(Double::parseDouble).toArray();
    }
}
