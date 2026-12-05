package app.tivimuse.companion;

import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import java.util.function.Function;

/** Bounded authenticated event stream; heartbeats do not query any media session. */
final class PushServer {
    private final String key;
    private final Predicate<JSONObject> command;
    private final Function<String, byte[]> artwork;
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Set<ArrayBlockingQueue<String>> clients = ConcurrentHashMap.newKeySet();
    private final ExecutorService workers = new ThreadPoolExecutor(0, 4, 20, TimeUnit.SECONDS,
        new SynchronousQueue<>(), new ThreadPoolExecutor.AbortPolicy());
    private volatile String state = "{\"protocol\":1,\"state\":\"idle\"}";
    private volatile boolean running;
    private ServerSocket server;
    PushServer(String key, Predicate<JSONObject> command, Function<String, byte[]> artwork) {
        this.key = key; this.command = command; this.artwork = artwork;
    }
    void start() {
        running = true;
        new Thread(() -> {
            try {
                server = new ServerSocket(); server.setReuseAddress(true);
                server.bind(new InetSocketAddress(42992));
                while (running) {
                    Socket socket = server.accept(); sockets.add(socket);
                    try { workers.execute(() -> handle(socket)); }
                    catch (RejectedExecutionException e) { sockets.remove(socket); socket.close(); }
                }
            } catch (IOException ignored) { running = false; }
            finally { try { if (server != null) server.close(); } catch (IOException ignored) { } }
        }, "TiviMuse companion listener").start();
    }
    void publish(String value) {
        state = value;
        for (ArrayBlockingQueue<String> queue : clients) { queue.poll(); queue.offer(value); }
    }
    private void handle(Socket socket) {
        ArrayBlockingQueue<String> queue = null;
        try (Socket ignored = socket) {
            socket.setSoTimeout(8000);
            InputStream input = new BufferedInputStream(socket.getInputStream());
            OutputStream output = new BufferedOutputStream(socket.getOutputStream());
            String first = line(input, 2048);
            Map<String, String> headers = new HashMap<>();
            for (int count = 0; ; count++) {
                if (count > 32) throw new IOException("Too many headers");
                String value = line(input, 2048);
                if (value.isEmpty()) break;
                int colon = value.indexOf(':');
                if (colon <= 0) throw new IOException("Invalid header");
                headers.put(value.substring(0, colon).toLowerCase(Locale.ROOT), value.substring(colon + 1).trim());
            }
            if (!MessageDigest.isEqual(("Bearer " + key).getBytes(StandardCharsets.UTF_8),
                headers.getOrDefault("authorization", "").getBytes(StandardCharsets.UTF_8))) {
                reply(output, "401 Unauthorized", "{}"); return;
            }
            if (first.startsWith("GET /v1/artwork?package=") && first.endsWith(" HTTP/1.1")) {
                String name = first.substring("GET /v1/artwork?package=".length(), first.length() - 9);
                if (!name.matches("[A-Za-z0-9_.]+")) { reply(output, "400 Bad Request", "{}"); return; }
                byte[] image = artwork.apply(name);
                if (image == null) { reply(output, "404 Not Found", "{}"); return; }
                output.write(("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nCache-Control: no-store\r\nContent-Length: "
                    + image.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                output.write(image); output.flush();
            } else if (first.equals("GET /v1/state HTTP/1.1")) {
                reply(output, "200 OK", state);
            } else if (first.equals("GET /v1/events HTTP/1.1")) {
                if (clients.size() >= 2) { reply(output, "503 Service Unavailable", "{}"); return; }
                queue = new ArrayBlockingQueue<>(1); clients.add(queue); queue.offer(state);
                output.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\n"
                    + "Cache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                output.flush();
                while (running && !socket.isClosed()) {
                    String next = queue.poll(20, TimeUnit.SECONDS);
                    output.write((next == null ? ": heartbeat\n\n" : "data: " + next + "\n\n").getBytes(StandardCharsets.UTF_8));
                    output.flush();
                }
            } else if (first.equals("POST /v1/command HTTP/1.1")) {
                int length = Integer.parseInt(headers.getOrDefault("content-length", "0"));
                if (length <= 0 || length > 8192 || headers.containsKey("transfer-encoding")) {
                    reply(output, "400 Bad Request", "{}"); return;
                }
                byte[] body = new byte[length];
                for (int at = 0; at < length;) {
                    int count = input.read(body, at, length - at);
                    if (count < 0) throw new EOFException(); at += count;
                }
                boolean accepted = command.test(new JSONObject(new String(body, StandardCharsets.UTF_8)));
                reply(output, accepted ? "200 OK" : "409 Conflict", "{\"ok\":" + accepted + "}");
            } else { reply(output, "404 Not Found", "{}"); }
        } catch (Exception ignored) {
        } finally { if (queue != null) clients.remove(queue); sockets.remove(socket); }
    }
    private static String line(InputStream input, int max) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        while (bytes.size() < max) {
            int value = input.read(); if (value < 0) throw new EOFException();
            if (value == '\n') return bytes.toString(StandardCharsets.US_ASCII.name()).replace("\r", "");
            bytes.write(value);
        }
        throw new IOException("Line too long");
    }
    private static void reply(OutputStream output, String status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        output.write(("HTTP/1.1 " + status + "\r\nContent-Type: application/json\r\nCache-Control: no-store\r\n"
            + "Content-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(bytes); output.flush();
    }
    void close() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        for (Socket socket : sockets) try { socket.close(); } catch (IOException ignored) { }
        workers.shutdownNow(); clients.clear();
    }
}
