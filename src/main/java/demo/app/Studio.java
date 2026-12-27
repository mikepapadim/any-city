package demo.app;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;

import dev.hardwood.InputFile;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import org.jboss.logging.Logger;
import uk.ac.manchester.tornado.api.options.RuntimeFlags;
import uk.ac.manchester.tornado.api.runtime.TornadoRuntimeProvider;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;

/** One thread owns the GPU and takes the pictures. Another reads cities, and hands each part over as soon as it is there. */
@ApplicationScoped
public class Studio {

    private static final Logger LOG = Logger.getLogger("Demo");
    private static final long MEMORY = 1200L << 20; // bytes of the GPU: leave the rest to others
    private static final long FRAME = 1_000_000_000L / 40; // ns
    private static final int ENOUGH = 500; // pictures of a thing that stands still, then the GPU rests

    /** @param problem empty, or why there are no pictures */
    public record Status(boolean ready, String problem, String device, double millis) {
    }

    /** What the page says about the city. */
    public record News(String place, String stage, String problem, long bytes, long all, double seconds, int buildings, int mapped, int floors, int guessed, float highest, float sunHeight,
            float sunCompass, double millis, String release, boolean cached, int asked) {
    }

    public record Found(float x, float y, float height, String source, String kind, int floors) {
    }

    /** Where the visitor looks from: around a point on the ground, metres and degrees. */
    record Camera(float x, float y, float distance, float compass, float pitch) {
    }

    record Hour(int day, double hour) {
    }

    interface Page {
        boolean ready();

        void picture(byte[] picture);

        void news(News news);
    }

    /** A city on its way to the GPU. */
    private record Next(City.Plan plan, int visit) {
    }

    private final CopyOnWriteArraySet<Page> pages = new CopyOnWriteArraySet<>();
    private final ExecutorService reader = Executors.newVirtualThreadPerTaskExecutor();
    private volatile Overture overture;
    private volatile Status status = new Status(false, "", "", 0);
    private volatile Camera camera = new Camera(0, 0, 1700, 30, 24);
    private volatile Hour hour = new Hour(172, 17.6);
    private volatile boolean guesses;
    private volatile double lat = 40.75;
    private volatile double lon = -73.985;
    private volatile Next next;
    private volatile City city;
    private volatile City.Plan shown;
    private volatile long readBefore; // bytes, when this city was asked for
    private volatile News news = new News("", "", "", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "", false, 0);
    private final Queue<Question> questions = new ConcurrentLinkedQueue<>();
    private volatile boolean guessing = true; // false when the networks do not work here
    private volatile long gpuMillis;
    private volatile boolean open = true;
    private volatile int visit; // counts the cities, so that a late part of the last one is not shown
    private Thread thread;
    private final long begin = System.nanoTime();

    void start(@Observes StartupEvent event) {
        thread = Thread.ofPlatform().name("gpu").daemon().start(() -> {
            try {
                run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable e) { // TornadoVM reports a missing GPU as an Error
                LOG.error("the demo has stopped", e);
                status = new Status(false, String.valueOf(e.getMessage()), "", 0);
            }
        });
    }

    void stop(@Observes ShutdownEvent event) throws InterruptedException {
        open = false;
        reader.shutdownNow();
        if (thread != null) {
            thread.join(2000);
        }
    }

    private float now() {
        return (System.nanoTime() - begin) / 1e9f;
    }

    /** The city that is part of the demo, so that there is something to see at once. */
    private List<Building> own() throws IOException {
        try (var in = Studio.class.getResourceAsStream("/first.parquet")) {
            return in == null ? List.of() : Store.read(InputFile.of(ByteBuffer.wrap(in.readAllBytes())));
        }
    }

    private static final String FIRST = "New York, Midtown";

    /** A question for the networks, which live on the thread of the GPU. */
    private record Question(float[] rows, CompletableFuture<float[]> answer) {
    }

    private void run() throws InterruptedException, IOException {
        System.getProperties().putIfAbsent("jitnn.backend", "tornado");
        TornadoRuntimeProvider.setProperty(RuntimeFlags.DEVICE_MEMORY, MEMORY); // before the first plan
        city = new City();
        var frame = ByteBuffer.allocate(4 * Eye.WIDTH * Eye.HEIGHT).order(ByteOrder.LITTLE_ENDIAN);
        var own = own();
        if (visit == 0) {
            news = facts(FIRST, own, new Overture.Tally(0, own.size(), 0, 0), "", 0, true, 0);
            arrived(own, new ArrayList<>(), 0);
        }
        try (var eye = new Eye(city)) {
            int count = 0;
            int still = 0;
            float grown = 0; // until when buildings grow
            Object[] before = {};
            float compass = -1;
            float height = -90;
            List<Guesser> guessers = null;
            while (open) {
                if (guessing && gpuMillis > 0 && (guessers != null || !questions.isEmpty() || now() > grown + 1)) {
                    guessers = answer(guessers);
                }
                var plan = next;
                if (plan != null) {
                    next = null;
                    if (plan.visit == visit) {
                        city.show(plan.plan);
                        eye.load();
                        shown = plan.plan;
                        eye.view.set(Rays.TOP, plan.plan.top);
                        grown = now() + 4;
                        still = 0;
                    }
                }
                var wanted = pages.stream().filter(Page::ready).toList();
                if (wanted.isEmpty() && gpuMillis > 0) {
                    Thread.sleep(4);
                    continue;
                }
                long start = System.nanoTime();
                var at = camera;
                var sun = Sun.at(lat, hour.day, hour.hour);
                Object[] scene = {at, sun, guesses, shown};
                boolean moved = !Arrays.equals(scene, before);
                boolean growing = now() < grown;
                boolean light = before.length > 0 && !sun.equals(before[1]) || growing;
                before = scene;
                if (moved || growing) {
                    still = 0;
                } else if (++still > ENOUGH) {
                    Thread.sleep(25);
                    wanted.forEach(page -> page.news(news));
                    still = ENOUGH;
                    continue;
                }
                stand(eye.view, at);
                if (sun.height() != height || sun.compass() != compass) {
                    height = sun.height();
                    compass = sun.compass();
                    Sun.shine(eye, height, compass);
                }
                eye.view.set(Rays.NOW, now());
                eye.view.set(Rays.GUESSES, guesses ? 1 : 0);
                eye.view.set(Rays.KEEP, light ? 6 : 160);
                eye.view.set(Rays.JITTER, still > 1 ? 1 : 0);
                eye.view.set(Rays.STILL, Math.max(still - 6, 0));
                eye.view.set(Rays.FRAME, count++ & 0xffff);
                eye.look();
                double millis = (System.nanoTime() - start) / 1e6;
                if (gpuMillis == 0) {
                    gpuMillis = Start.millis();
                    LOG.infof("the first picture is there after %d ms: %s", gpuMillis, eye.device());
                }
                status = new Status(true, "", eye.device(), count < 20 ? millis : 0.95 * status.millis + 0.05 * millis);
                if (!wanted.isEmpty()) {
                    frame.asIntBuffer().put(eye.picture.toHeapArray());
                    byte[] copy = frame.array().clone();
                    var facts = news;
                    var say = new News(facts.place, facts.stage, facts.problem, facts.stage.isEmpty() || overture == null ? facts.bytes : overture.arrived.sum() - readBefore, facts.all, facts.seconds, facts.buildings, facts.mapped, facts.floors, facts.guessed, facts.highest,
                            Math.round(height * 10) / 10f, Math.round(compass), Math.round(status.millis * 10) / 10.0, facts.release, facts.cached, facts.asked);
                    wanted.forEach(page -> {
                        page.picture(copy);
                        page.news(say);
                    });
                }
                Thread.sleep(Math.max(0, (FRAME - (System.nanoTime() - start)) / 1_000_000));
            }
        }
    }

    private static void stand(FloatArray view, Camera at) {
        double pitch = Math.toRadians(at.pitch);
        double compass = Math.toRadians(at.compass);
        float flat = (float) (at.distance * Math.cos(pitch));
        float z = 30;
        Eye.stand(view, at.x - flat * (float) Math.sin(compass), at.y - flat * (float) Math.cos(compass), z + at.distance * (float) Math.sin(pitch), at.x, at.y, z, 0.72f);
    }

    /** Goes to another place. The parts of its city are shown as they arrive. */
    void go(String place, double toLon, double toLat) {
        int mine;
        synchronized (this) {
            mine = ++visit;
        }
        lat = toLat;
        lon = toLon;
        news = new News(place, "Looking for the right part of the file", "", 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "", false, 0);
        reader.execute(() -> {
            long start = System.nanoTime();
            var all = new ArrayList<Building>();
            var born = new ArrayList<Float>();
            try {
                if (overture == null) {
                    synchronized (this) {
                        overture = overture == null ? new Overture() : overture;
                    }
                }
                var release = overture.release();
                var file = Store.file(release.name(), toLon, toLat);
                if (Files.exists(file)) {
                    all.addAll(Store.read(InputFile.of(file)));
                    var kept = new Overture.Tally(0, all.size(), 0, Files.size(file));
                    publish(mine, facts(place, all, kept, "Guessing the heights that are not mapped", start, true, 0));
                    publish(mine, facts(place, all, kept, "", start, true, whole(all, born, mine)));
                    return;
                }
                long before = overture.arrived.sum();
                readBefore = before;
                var tally = overture.read(toLon, toLat, batch -> {
                    if (mine != visit) {
                        throw new IllegalStateException("the visitor has gone on to another city");
                    }
                    all.addAll(batch);
                    arrived(all, born, mine);
                    publish(mine, facts(place, all, new Overture.Tally(0, 0, 0, overture.arrived.sum() - before), "Reading", start, false, 0));
                });
                publish(mine, facts(place, all, tally, "Guessing the heights that are not mapped", start, false, 0));
                publish(mine, facts(place, all, tally, "", start, false, whole(all, born, mine)));
                if (all.isEmpty()) {
                    arrived(all, born, mine);
                    publish(mine, problem(place, "Nobody has mapped a building there."));
                } else {
                    Store.write(file, all);
                }
                LOG.infof("%s: %d buildings from %.1f MB in %.1f s, %d broken", place, tally.buildings(), tally.bytes() / 1e6, (System.nanoTime() - start) / 1e9, tally.broken());
            } catch (IOException | RuntimeException e) {
                if (mine == visit) {
                    LOG.warnf("%s: %s", place, e);
                    publish(mine, problem(place, all.isEmpty() ? "The map does not answer. Is this computer online?" : "The map stopped answering; a part of the city is missing."));
                }
            }
        });
    }

    /** Between two pictures. The first time, it loads the networks and asks them something, so that the GPU has their code before a visitor waits. */
    private List<Guesser> answer(List<Guesser> guessers) {
        try {
            if (guessers == null) {
                guessers = Guesser.trained();
                Guesser.together(guessers, new float[Features.COUNT]);
            }
            for (var question = questions.poll(); question != null; question = questions.poll()) {
                question.answer.complete(Guesser.together(guessers, question.rows));
            }
        } catch (IOException | RuntimeException | Error e) { // TornadoVM reports some trouble as an Error
            guessing = false;
            LOG.warn("the networks do not work here, so a simple rule guesses the heights", e);
        }
        return guessers;
    }

    private float[] ask(float[] rows) {
        var question = new Question(rows, new CompletableFuture<>());
        questions.add(question);
        try {
            return question.answer.get(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("stopped", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("the networks do not answer", e);
        }
    }

    /** Shows a city that is there as a whole, with the heights that the networks guess. */
    private int whole(List<Building> all, List<Float> born, int mine) {
        if (guessing && !all.isEmpty()) {
            try {
                long start = System.nanoTime();
                var heights = Heights.learned(all, this::ask);
                arrived(all, heights, born, mine);
                int asked = (int) IntStream.range(0, all.size()).filter(i -> heights.sources()[i] != City.MAPPED && all.get(i).role() != Building.PART).count();
                LOG.infof("the networks guessed %d heights in %d ms", asked, (System.nanoTime() - start) / 1_000_000);
                return asked;
            } catch (IllegalStateException e) {
                LOG.warnf("a simple rule guesses the heights: %s", e.getMessage());
            }
        }
        arrived(all, born, mine);
        return 0;
    }

    private void publish(int mine, News facts) {
        if (mine == visit) {
            news = facts;
        }
    }

    private static News problem(String place, String text) {
        return new News(place, "", text, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, "", false, 0);
    }

    /** Makes the plan of what is there so far. New buildings rise from the middle outwards. */
    private void arrived(List<Building> all, List<Float> born, int mine) {
        arrived(all, Heights.simple(all), born, mine);
    }

    private void arrived(List<Building> all, Heights.Known known, List<Float> born, int mine) {
        float now = now() + 0.15f;
        for (int i = born.size(); i < all.size(); i++) {
            float[] w = all.get(i).walls();
            born.add(now + (float) Math.sqrt(w[0] * w[0] + w[1] * w[1]) / 1500);
        }
        var starts = new float[all.size()];
        for (int i = 0; i < starts.length; i++) {
            starts[i] = born.get(i);
        }
        var plan = new City.Plan(all, known.heights(), known.sources(), starts, lon, lat);
        if (mine == visit) {
            next = new Next(plan, mine);
        }
    }

    private News facts(String place, List<Building> all, Overture.Tally tally, String stage, long start, boolean cached, int asked) {
        int mapped = 0;
        int floors = 0;
        int count = 0;
        float highest = 0;
        for (var b : all) {
            if (b.role() == Building.PART) {
                continue;
            }
            count++;
            if (b.height() > 0) {
                mapped++;
                highest = Math.max(highest, b.height());
            } else if (b.floors() > 0) {
                floors++;
            }
        }
        String release = "";
        long bytes = 0;
        try {
            if (overture != null) {
                release = overture.release().name();
                bytes = overture.release().bytes();
            }
        } catch (IOException e) {
            LOG.debug("no release", e);
        }
        return new News(place, stage, "", tally.bytes(), bytes, start == 0 ? 0 : (System.nanoTime() - start) / 1e9, count, mapped, floors, count - mapped - floors, highest, 0, 0, 0, release, cached, asked);
    }

    /** What is at a spot of the picture. The kernel's own method, run by the CPU: one ray is no work for a GPU. */
    Found find(float across, float down) {
        var plan = shown;
        if (plan == null || !(across >= 0 && across <= 1 && down >= 0 && down <= 1)) {
            return null;
        }
        var view = new FloatArray(Rays.VIEW);
        stand(view, camera);
        view.set(Rays.TOP, plan.top);
        view.set(Rays.NOW, now());
        int block = Rays.find(city, view, across, down);
        if (block < 0 || block >= plan.blockCount) {
            return null;
        }
        var building = plan.buildings.get(block);
        String use = building.use() != null ? building.use() : building.kind();
        return new Found(across, down, plan.height(block), new String[] {"mapped", "from its floors", "guessed"}[plan.source(block)], use == null ? "" : use.replace('_', ' '), building.floors());
    }

    void look(Camera to) {
        camera = to;
    }

    void hour(int day, double at) {
        hour = new Hour(day, at);
    }

    void guesses(boolean show) {
        guesses = show;
    }

    void watch(Page page) {
        pages.add(page);
    }

    void leave(Page page) {
        pages.remove(page);
    }

    /** From the start of the JVM to the first picture of the GPU; 0 until then. */
    long gpuMillis() {
        return gpuMillis;
    }

    Status status() {
        return status;
    }
}
