package demo.app;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

class RemoteTest {

    private static final byte[] FILE = new byte[5_000_000];

    static {
        new Random(1).nextBytes(FILE);
    }

    /** @param stalls how many answers stop halfway */
    private static HttpServer server(int stalls, int status) throws IOException {
        var left = new AtomicInteger(stalls);
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            if (exchange.getRequestMethod().equals("HEAD")) {
                exchange.getResponseHeaders().add("Content-Length", "" + FILE.length);
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            String[] range = exchange.getRequestHeaders().getFirst("Range").substring(6).split("-");
            byte[] part = Arrays.copyOfRange(FILE, Integer.parseInt(range[0]), Integer.parseInt(range[1]) + 1);
            exchange.sendResponseHeaders(status, part.length);
            if (left.getAndDecrement() > 0) {
                exchange.getResponseBody().write(part, 0, part.length / 2);
                exchange.getResponseBody().flush();
                try {
                    Thread.sleep(60_000);
                } catch (InterruptedException e) {
                    return;
                }
            }
            exchange.getResponseBody().write(part);
            exchange.close();
        });
        server.start();
        return server;
    }

    @Test
    void anAnswerThatStopsHalfwayIsAskedForAgain() throws IOException {
        var server = server(1, 206);
        var bytes = new LongAdder();
        var file = new Remote("http://127.0.0.1:" + server.getAddress().getPort() + "/f", bytes);
        file.open();
        assertEquals(FILE.length, file.length());
        long start = System.nanoTime();
        var got = new byte[4_900_000];
        file.readRange(1000, got.length).get(got);
        assertArrayEquals(Arrays.copyOfRange(FILE, 1000, 1000 + got.length), got);
        assertEquals(got.length, bytes.sum());
        assertTrue((System.nanoTime() - start) / 1e9 < 12);
        server.stop(0);
    }

    @Test
    void aServerThatKnowsNoRangesIsRefused() throws IOException {
        var server = server(0, 200);
        var file = new Remote("http://127.0.0.1:" + server.getAddress().getPort() + "/f", new LongAdder());
        assertThrows(IOException.class, () -> file.readRange(0, 100));
        server.stop(0);
    }

    @Test
    void waitsForAServerThatRefusesAtFirst() throws Exception {
        int port;
        try (var free = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            port = free.getLocalPort();
        }
        var late = HttpServer.create();
        late.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Length", "7");
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        var opener = Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(1000);
                late.bind(new InetSocketAddress("127.0.0.1", port), 0);
                late.start();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        try {
            var remote = new Remote("http://127.0.0.1:" + port + "/", new LongAdder());
            remote.open();
            assertEquals(7, remote.length());
        } finally {
            opener.join();
            late.stop(0);
        }
    }
}
