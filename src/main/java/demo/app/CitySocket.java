package demo.app;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import io.quarkus.websockets.next.OnBinaryMessage;
import io.quarkus.websockets.next.OnClose;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.WebSocketConnection;
import io.vertx.core.buffer.Buffer;
import jakarta.inject.Inject;
import tools.jackson.databind.ObjectMapper;

/** The view and the hour in, pictures and news out. The connection comes as a parameter: an injected one does not work on the GPU thread. */
@WebSocket(path = "/city")
public class CitySocket {

    private static final Map<String, Screen> SCREENS = new ConcurrentHashMap<>();

    @Inject
    Studio studio;

    @Inject
    ObjectMapper json;

    /** One of these is not null, or none. */
    public record Said(float[] look, double[] sun, Boolean guesses, float[] find) {
    }

    /** A page. It says when it has drawn a picture, so that a slow one is not flooded, and a hidden one gets none. */
    private static final class Screen implements Studio.Page {
        private final WebSocketConnection connection;
        private final ObjectMapper json;
        private final AtomicInteger underWay = new AtomicInteger();
        private Studio.News last;

        Screen(WebSocketConnection connection, ObjectMapper json) {
            this.connection = connection;
            this.json = json;
        }

        @Override
        public boolean ready() {
            return underWay.get() < 3;
        }

        @Override
        public void picture(byte[] picture) {
            underWay.incrementAndGet();
            connection.sendBinary(Buffer.buffer(picture)).subscribe().with(done -> { }, failed -> { });
        }

        @Override
        public void news(Studio.News news) {
            if (!news.equals(last)) {
                last = news;
                connection.sendText(json.writeValueAsString(news)).subscribe().with(done -> { }, failed -> { });
            }
        }
    }

    @OnOpen
    void open(WebSocketConnection connection) {
        var screen = new Screen(connection, json);
        SCREENS.put(connection.id(), screen);
        studio.watch(screen);
    }

    @OnClose
    void close(WebSocketConnection connection) {
        var screen = SCREENS.remove(connection.id());
        if (screen != null) {
            studio.leave(screen);
        }
    }

    /** A picture was drawn. */
    @OnBinaryMessage
    void drawn(WebSocketConnection connection, Buffer message) {
        var screen = SCREENS.get(connection.id());
        if (screen != null) {
            screen.underWay.updateAndGet(n -> Math.max(n - 1, 0));
        }
    }

    @OnTextMessage
    void hear(WebSocketConnection connection, String message) {
        var said = json.readValue(message, Said.class);
        float[] look = said.look;
        if (look != null && look.length == 5 && finite(look)) {
            studio.look(new Studio.Camera(Math.clamp(look[0], -2600, 2600), Math.clamp(look[1], -2600, 2600), Math.clamp(look[2], 60, 6000), look[3] % 360, Math.clamp(look[4], 3, 89)));
        }
        double[] sun = said.sun;
        if (sun != null && sun.length == 2 && sun[0] >= 1 && sun[0] <= 366 && sun[1] >= 0 && sun[1] <= 24) {
            studio.hour((int) sun[0], sun[1]);
        }
        if (said.guesses != null) {
            studio.guesses(said.guesses);
        }
        if (said.find != null && said.find.length == 2) {
            var found = studio.find(said.find[0], said.find[1]);
            connection.sendText(json.writeValueAsString(java.util.Collections.singletonMap("found", found))).subscribe().with(done -> { }, failed -> { });
        }
    }

    private static boolean finite(float[] numbers) {
        for (float number : numbers) {
            if (!Float.isFinite(number)) {
                return false;
            }
        }
        return true;
    }
}
