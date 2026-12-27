package demo.app;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.atomic.LongAdder;

import dev.hardwood.InputFile;

/** A file on a web server, for Hardwood: it asks for ranges, and only those are sent. Counts the bytes that really arrive. */
final class Remote implements InputFile {

    static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final int TRIES = 4;
    private static final int PIECE = 4 << 20; // a long range comes in pieces, side by side

    private final URI address;
    private final LongAdder arrived;
    private volatile long length = -1;

    Remote(String address, LongAdder arrived) {
        this.address = URI.create(address);
        this.arrived = arrived;
    }

    @Override
    public void open() throws IOException {
        if (length < 0) {
            var answer = send(HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(20)).method("HEAD", HttpRequest.BodyPublishers.noBody()).build());
            if (answer.statusCode() != 200) {
                throw new IOException(address.getHost() + " answers " + answer.statusCode());
            }
            length = answer.headers().firstValueAsLong("Content-Length").orElseThrow(() -> new IOException("no length for " + name()));
        }
    }

    @Override
    public ByteBuffer readRange(long offset, int size) throws IOException {
        var all = new byte[size];
        int pieces = (size + PIECE - 1) / PIECE;
        if (pieces <= 1) {
            fetch(offset, all, 0, size);
            return ByteBuffer.wrap(all);
        }
        var failure = new IOException[1];
        var threads = new Thread[pieces];
        for (int i = 0; i < pieces; i++) {
            int from = i * PIECE;
            threads[i] = Thread.ofVirtual().start(() -> {
                try {
                    fetch(offset + from, all, from, Math.min(PIECE, size - from));
                } catch (IOException e) {
                    synchronized (failure) {
                        failure[0] = e;
                    }
                }
            });
        }
        try {
            for (var thread : threads) {
                thread.join();
            }
        } catch (InterruptedException e) {
            for (var thread : threads) {
                thread.interrupt();
            }
            Thread.currentThread().interrupt();
            throw new IOException("stopped", e);
        }
        synchronized (failure) {
            if (failure[0] != null) {
                throw failure[0];
            }
        }
        return ByteBuffer.wrap(all);
    }

    private void fetch(long offset, byte[] to, int at, int size) throws IOException {
        if (size == 0) {
            return;
        }
        var answer = send(HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(30)).header("Range", "bytes=" + offset + "-" + (offset + size - 1)).build());
        if (answer.statusCode() != 206 || answer.body().length != size) {
            throw new IOException(address.getHost() + " answers " + answer.statusCode() + " with " + answer.body().length + " of " + size + " bytes");
        }
        System.arraycopy(answer.body(), 0, to, at, size);
    }

    private HttpResponse<byte[]> send(HttpRequest request) throws IOException {
        for (int i = 1; ; i++) {
            try {
                var answer = CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
                arrived.add(answer.body().length);
                if (answer.statusCode() < 500 || i == TRIES) {
                    return answer;
                }
            } catch (IOException e) {
                if (i == TRIES) {
                    throw e;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("stopped", e);
            }
            try {
                Thread.sleep(200L << i);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("stopped", e);
            }
        }
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public String name() {
        return address.toString();
    }

    @Override
    public void close() {
    }
}
