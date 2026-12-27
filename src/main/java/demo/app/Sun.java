package demo.app;

/** Light by the height of the sun: the colours of the sun and the sky, and how long a camera would look. Chosen by eye, not measured. */
final class Sun {

    private static final float[][] STEPS = { // height in degrees; sunlight; zenith; horizon; exposure; windows
            {-12, 0, 0, 0, .006f, .010f, .028f, .020f, .024f, .045f, 1.9f, 1},
            {-5, 0, 0, 0, .030f, .048f, .110f, .200f, .110f, .100f, 1.7f, 1},
            {0, .55f, .20f, .06f, .090f, .130f, .240f, .620f, .330f, .200f, 1.25f, .55f},
            {6, 2.6f, 1.45f, .62f, .150f, .230f, .400f, .680f, .520f, .400f, .95f, .05f},
            {20, 3.6f, 2.95f, 2.05f, .170f, .300f, .560f, .560f, .640f, .740f, .80f, 0},
            {60, 4.0f, 3.65f, 3.10f, .160f, .310f, .640f, .500f, .640f, .820f, .72f, 0}};

    private Sun() {
    }

    /** @param height above the horizon, @param compass from north over east, both in degrees */
    static void shine(Eye eye, float height, float compass) {
        double up = Math.toRadians(height);
        double around = Math.toRadians(compass);
        eye.set(Rays.SUN, (float) (Math.cos(up) * Math.sin(around)), (float) (Math.cos(up) * Math.cos(around)), (float) Math.sin(up));
        int i = 0;
        while (i < STEPS.length - 2 && height > STEPS[i + 1][0]) {
            i++;
        }
        float part = Math.clamp((height - STEPS[i][0]) / (STEPS[i + 1][0] - STEPS[i][0]), 0, 1);
        var now = new float[12];
        for (int j = 1; j < 12; j++) {
            now[j] = STEPS[i][j] + part * (STEPS[i + 1][j] - STEPS[i][j]);
        }
        eye.set(Rays.SUNLIGHT, now[1], now[2], now[3]);
        eye.set(Rays.ZENITH, now[4], now[5], now[6]);
        eye.set(Rays.HORIZON, now[7], now[8], now[9]);
        eye.view.set(Rays.EXPOSURE, now[10]);
        eye.view.set(Rays.NIGHT, now[11]);
    }
}
