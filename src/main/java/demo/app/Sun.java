package demo.app;

/** Light by the height of the sun: the colours of the sun and the sky, and how long a camera would look. Chosen by eye, not measured. */
final class Sun {

    private static final float[][] STEPS = { // height in degrees; sunlight; zenith; horizon; exposure; windows
            {-14, 0, 0, 0, .006f, .010f, .026f, .014f, .020f, .042f, 1.5f, 1},
            {-6, 0, 0, 0, .020f, .036f, .090f, .110f, .075f, .095f, 1.5f, 1},
            {-1, .10f, .03f, .01f, .055f, .080f, .170f, .520f, .230f, .140f, 1.3f, .7f},
            {5, 3.4f, 1.75f, .70f, .120f, .200f, .380f, .720f, .500f, .350f, .95f, .08f},
            {18, 4.6f, 3.65f, 2.45f, .130f, .260f, .540f, .520f, .620f, .740f, .78f, 0},
            {60, 5.0f, 4.55f, 3.85f, .110f, .260f, .600f, .420f, .600f, .820f, .66f, 0}};

    /** @param height above the horizon, compass from north over east, both in degrees */
    record Place(float height, float compass) {
    }

    /**
     * Where the sun is.
     *
     * @param hour
     *     by the sun itself: at 12 it is highest
     */
    static Place at(double lat, int day, double hour) {
        double tilt = Math.asin(0.39779 * Math.cos(Math.toRadians(0.98565 * (day + 10) + 1.914 * Math.sin(Math.toRadians(0.98565 * (day - 2))))) * -1);
        double turn = Math.toRadians(15 * (hour - 12));
        double here = Math.toRadians(lat);
        double up = Math.asin(Math.sin(here) * Math.sin(tilt) + Math.cos(here) * Math.cos(tilt) * Math.cos(turn));
        double east = -Math.cos(tilt) * Math.sin(turn);
        double north = Math.cos(here) * Math.sin(tilt) - Math.sin(here) * Math.cos(tilt) * Math.cos(turn);
        return new Place((float) Math.toDegrees(up), (float) ((Math.toDegrees(Math.atan2(east, north)) + 360) % 360));
    }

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
