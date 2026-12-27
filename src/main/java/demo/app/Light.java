package demo.app;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/** From a few rays for each dot, which give a grainy picture, to one that can be shown. After Inferno4j. */
final class Light {

    private Light() {
    }

    // tag::steady[]
    /** Finds each dot in the frame before, and adds the new light to what was known there. */
    static void steady(KernelContext context, FloatArray view, FloatArray before, FloatArray hit, FloatArray fallen, FloatArray past, FloatArray depth, FloatArray now, int width, int height) {
        int dot = context.globalIdy * width + context.globalIdx;
        float t = hit.get(Rays.HIT * dot + Rays.T);
        float lens = view.get(Rays.LENS);
        float across = ((context.globalIdx + 0.5f) / width * 2 - 1) * lens;
        float over = (1 - (context.globalIdy + 0.5f) / height * 2) * lens * height / width;
        float length = TornadoMath.sqrt(1 + across * across + over * over);
        float x = view.get(0) - before.get(0) + (view.get(9) + across * view.get(3) + over * view.get(6)) * t / length;
        float y = view.get(1) - before.get(1) + (view.get(10) + across * view.get(4) + over * view.get(7)) * t / length;
        float z = view.get(2) - before.get(2) + (view.get(11) + across * view.get(5) + over * view.get(8)) * t / length;
        float ahead = x * before.get(9) + y * before.get(10) + z * before.get(11);
        float aside = x * before.get(3) + y * before.get(4) + z * before.get(5);
        float above = x * before.get(6) + y * before.get(7) + z * before.get(8);
        float then = TornadoMath.sqrt(x * x + y * y + z * z);
        float column = (aside / ahead / before.get(Rays.LENS) + 1) * 0.5f * width - 0.5f;
        float row = (1 - above / ahead / (before.get(Rays.LENS) * height / width)) * 0.5f * height - 0.5f;
        float r = 0;
        float g = 0;
        float b = 0;
        float count = 0;
        float sum = 0;
        if (ahead > 0 && t < Rays.FAR && column > -1 && row > -1 && column < width && row < height) {
            int left = (int) TornadoMath.floor(column);
            int top = (int) TornadoMath.floor(row);
            for (int i = 0; i < 4; i++) {
                int px = left + (i & 1);
                int py = top + (i >> 1);
                if (px >= 0 && py >= 0 && px < width && py < height) {
                    int old = py * width + px;
                    float weight = ((i & 1) == 0 ? 1 - (column - left) : column - left) * ((i >> 1) == 0 ? 1 - (row - top) : row - top);
                    if (TornadoMath.abs(depth.get(old) - then) < 0.02f * then + 0.3f) { // the same surface?
                        r += weight * past.get(4 * old);
                        g += weight * past.get(4 * old + 1);
                        b += weight * past.get(4 * old + 2);
                        count += weight * past.get(4 * old + 3);
                        sum += weight;
                    }
                }
            }
        }
        float known = sum > 0.05f ? TornadoMath.min(count / sum, view.get(Rays.KEEP)) : 0;
        float fresh = 1 / (known + 1);
        float old = sum > 0.05f ? (1 - fresh) / sum : 0;
        now.set(4 * dot, r * old + fallen.get(4 * dot) * fresh);
        now.set(4 * dot + 1, g * old + fallen.get(4 * dot + 1) * fresh);
        now.set(4 * dot + 2, b * old + fallen.get(4 * dot + 2) * fresh);
        now.set(4 * dot + 3, known + 1);
    }
    // end::steady[]

    /** Keeps this frame for the next. */
    static void remember(KernelContext context, FloatArray hit, FloatArray now, FloatArray past, FloatArray depth) {
        int dot = context.globalIdx;
        for (int i = 0; i < 4; i++) {
            past.set(4 * dot + i, now.get(4 * dot + i));
        }
        depth.set(dot, hit.get(Rays.HIT * dot + Rays.T));
    }

    /** Averages with dots {@code step} away, but only on the same surface: a corner stays sharp. */
    static void smooth(KernelContext context, FloatArray hit, FloatArray from, FloatArray to, int step, int width, int height) {
        int x = context.globalIdx;
        int y = context.globalIdy;
        int dot = y * width + x;
        int its = Rays.HIT * dot;
        float t = hit.get(its);
        float nx = hit.get(its + 1);
        float ny = hit.get(its + 2);
        float nz = hit.get(its + 3);
        float seen = from.get(4 * dot + 3);
        float mine = from.get(4 * dot) + from.get(4 * dot + 1) + from.get(4 * dot + 2);
        float strict = TornadoMath.min(seen, 32) * 0.35f / (mine + 0.05f); // the longer it was watched, the less it is mixed
        float r = 0;
        float g = 0;
        float b = 0;
        float sum = 0;
        for (int j = -2; j <= 2; j++) {
            for (int i = -2; i <= 2; i++) {
                int px = x + i * step;
                int py = y + j * step;
                if (px >= 0 && py >= 0 && px < width && py < height) {
                    int other = py * width + px;
                    int theirs = Rays.HIT * other;
                    float alike = nx * hit.get(theirs + 1) + ny * hit.get(theirs + 2) + nz * hit.get(theirs + 3);
                    float far = TornadoMath.abs(hit.get(theirs) - t) / (t * 0.015f * step + 0.5f);
                    float light = from.get(4 * other) + from.get(4 * other + 1) + from.get(4 * other + 2);
                    float weight = i == 0 && j == 0 ? 1 : alike > 0.9f ? TornadoMath.exp(-(i * i + j * j) * 0.3f - far - strict * TornadoMath.abs(light - mine)) : 0;
                    r += weight * from.get(4 * other);
                    g += weight * from.get(4 * other + 1);
                    b += weight * from.get(4 * other + 2);
                    sum += weight;
                }
            }
        }
        to.set(4 * dot, r / sum);
        to.set(4 * dot + 1, g / sum);
        to.set(4 * dot + 2, b / sum);
        to.set(4 * dot + 3, seen);
    }

    /** Light on a surface of some colour, seen through the air, as the numbers of a screen. */
    static void print(KernelContext context, FloatArray view, FloatArray hit, FloatArray light, FloatArray settled, IntArray picture) {
        int dot = context.globalIdx;
        int its = Rays.HIT * dot;
        float t = hit.get(its);
        float haze = t >= Rays.FAR ? 0 : 1 - TornadoMath.exp(-t / 14000 - (hit.get(its + Rays.BLOCK) < 0 ? TornadoMath.max(t - 3200, 0) / 1800 : 0));
        float exposure = view.get(Rays.EXPOSURE);
        float fresh = 1 / (view.get(Rays.STILL) + 1); // while nothing moves, pictures are averaged, and edges become smooth
        int colour = 0xff000000;
        for (int i = 0; i < 3; i++) {
            float v = hit.get(its + Rays.COLOUR + i) * light.get(4 * dot + i) + hit.get(its + Rays.GLOW + i);
            v = (v * (1 - haze) + view.get(Rays.HORIZON + i) * haze) * exposure;
            v = v * (2.51f * v + 0.03f) / (v * (2.43f * v + 0.59f) + 0.14f); // the curve of film
            v = TornadoMath.sqrt(TornadoMath.clamp(v, 0, 1));
            v = fresh * v + (1 - fresh) * settled.get(3 * dot + i);
            settled.set(3 * dot + i, v);
            colour |= (int) (255 * v + 0.5f) << (8 * i);
        }
        picture.set(dot, colour);
    }
}
