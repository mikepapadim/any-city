package demo.app;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.LongAdder;

import dev.hardwood.InputFile;

/** A file on a web server, for Hardwood: it asks for ranges, and only those are sent. Counts the bytes that really arrive. */
final class Remote implements InputFile {

    static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final int[] PATIENCE = {6, 12, 25, 60}; // seconds, for each try
    private static final int PIECE = 2 << 20; // a long range comes in pieces, side by side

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
            var answer = send(HttpRequest.newBuilder(address).method("HEAD", HttpRequest.BodyPublishers.noBody()).build());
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
        var answer = send(HttpRequest.newBuilder(address).header("Range", "bytes=" + offset + "-" + (offset + size - 1)).build());
        if (answer.statusCode() != 206 || answer.body().length != size) {
            throw new IOException(address.getHost() + " answers " + answer.statusCode() + " with " + answer.body().length + " of " + size + " bytes");
        }
        System.arraycopy(answer.body(), 0, to, at, size);
    }

    /** Asks again if an answer does not come, or stops on the way: the timeout of the client ends with the headers, so the whole answer has its own. */
    private HttpResponse<byte[]> send(HttpRequest request) throws IOException {
        for (int i = 0; ; i++) {
            boolean last = i == PATIENCE.length - 1;
            var answer = CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            try {
                var got = answer.get(PATIENCE[i], TimeUnit.SECONDS);
                arrived.add(got.body().length);
                if (got.statusCode() < 500 || last) {
                    return got;
                }
                pause(i);
            } catch (TimeoutException e) {
                answer.cancel(true);
                if (last) {
                    throw new IOException(address.getHost() + " is too slow", e);
                }
            } catch (ExecutionException e) {
                if (last) {
                    throw new IOException(e.getCause().toString(), e.getCause());
                }
                pause(i); // a refused connection fails at once, so without this all tries would be over at once
            } catch (InterruptedException e) {
                answer.cancel(true);
                Thread.currentThread().interrupt();
                throw new IOException("stopped", e);
            }
        }
    }

    private static void pause(int tries) throws IOException {
        try {
            Thread.sleep(500L << tries);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("stopped", e);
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
