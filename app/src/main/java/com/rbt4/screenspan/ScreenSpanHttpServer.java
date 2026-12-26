package com.rbt4.screenspan;

import android.net.Uri;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ScreenSpanHttpServer {
    public static final String TOKEN_HEADER = "X-ScreenSpan-Token";

    public interface Controller {
        String stateJson();
        void apply(float[] quad);
        void reset();
        void setMode(int mode);
        void setBrightness(float brightness);
        void showCalibration(boolean visible);
        void startScan();
        void finishScan();
        void play(Uri uri);
        void startUpdate();
    }

    private final Controller controller;
    private final String token;
    private final ExecutorService clients = Executors.newFixedThreadPool(4);
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private final int port;

    public ScreenSpanHttpServer(Controller controller, int port, String token) {
        this.controller = controller;
        this.port = port;
        this.token = token;
    }

    public void start() throws IOException {
        if (running) return;
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(port), 8);
        running = true;
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket socket = serverSocket.accept();
                    clients.submit(() -> handle(socket));
                } catch (IOException e) {
                    if (running) e.printStackTrace();
                }
            }
        }, "ScreenSpan-http");
        acceptThread.start();
    }

    public void stop() {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
        clients.shutdownNow();
    }

    public String address() {
        String ip = NetworkUtils.localIpv4();
        return ip == null ? "" : "http://" + ip + ":" + port;
    }

    private void handle(Socket socket) {
        try (socket;
             BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             OutputStream output = socket.getOutputStream()) {
            socket.setSoTimeout(10_000);
            String request = reader.readLine();
            if (request == null || request.trim().isEmpty()) return;
            if (request.length() > 8192) {
                respond(output, 414, "text/plain", "Request target too long");
                return;
            }
            String[] parts = request.split(" ");
            if (parts.length < 2 || !"GET".equals(parts[0])) {
                respond(output, 405, "text/plain", "Method not allowed");
                return;
            }
            String target = parts[1];
            Map<String, String> headers = new HashMap<>();
            int headerBytes = 0;
            int headerCount = 0;
            while (true) {
                String header = reader.readLine();
                if (header == null || header.isEmpty()) break;
                headerBytes += header.length();
                headerCount++;
                if (header.length() > 8192 || headerBytes > 32 * 1024 || headerCount > 64) {
                    respond(output, 431, "text/plain", "Request headers too large");
                    return;
                }
                int colon = header.indexOf(':');
                if (colon > 0) headers.put(header.substring(0, colon).trim().toLowerCase(Locale.US),
                        header.substring(colon + 1).trim());
            }
            String suppliedToken = headers.get(TOKEN_HEADER.toLowerCase(Locale.US));
            if (suppliedToken == null || !constantTimeEquals(token, suppliedToken)) {
                respond(output, 403, "application/json", "{\"error\":\"not paired\"}");
                return;
            }

            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) {
                path = target.substring(0, q);
                query = target.substring(q + 1);
            }
            Map<String, String> parameters = query(query);

            if ("/".equals(path) || "/state".equals(path)) {
                respond(output, 200, "application/json", controller.stateJson());
            } else if ("/apply".equals(path)) {
                controller.apply(parseQuad(parameters.get("q")));
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/reset".equals(path)) {
                controller.reset();
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/mode".equals(path)) {
                controller.setMode(integer(parameters.get("v"), 2));
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/brightness".equals(path)) {
                controller.setBrightness(number(parameters.get("v"), 0.48f));
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/calibration".equals(path)) {
                controller.showCalibration(integer(parameters.get("v"), 1) == 1);
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/scan/start".equals(path)) {
                controller.startScan();
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/scan/finish".equals(path)) {
                controller.finishScan();
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/play".equals(path)) {
                String raw = parameters.get("uri");
                if (raw == null || raw.trim().isEmpty()) throw new IllegalArgumentException("missing uri");
                Uri media = Uri.parse(raw);
                String scheme = media.getScheme();
                if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                    respond(output, 415, "application/json", "{\"error\":\"unsupported media URL\"}");
                    return;
                }
                controller.play(media);
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else if ("/update".equals(path)) {
                controller.startUpdate();
                respond(output, 200, "application/json", "{\"ok\":true}");
            } else {
                respond(output, 404, "text/plain", "Not found");
            }
        } catch (Exception ignored) {
        }
    }

    private static void respond(OutputStream output, int code, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String status = switch (code) {
            case 200 -> "OK";
            case 403 -> "Forbidden";
            case 405 -> "Method Not Allowed";
            case 414 -> "URI Too Long";
            case 415 -> "Unsupported Media Type";
            case 431 -> "Request Header Fields Too Large";
            default -> "Not Found";
        };
        String headers = "HTTP/1.1 " + code + " " + status + "\r\n" +
                "Content-Type: " + type + "; charset=utf-8\r\n" +
                "Content-Length: " + bytes.length + "\r\n" +
                "Cache-Control: no-store\r\n" +
                "Connection: close\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.UTF_8));
        output.write(bytes);
        output.flush();
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        byte[] a = expected.getBytes(StandardCharsets.UTF_8);
        byte[] b = actual.getBytes(StandardCharsets.UTF_8);
        int diff = a.length ^ b.length;
        int length = Math.max(a.length, b.length);
        for (int i = 0; i < length; i++) {
            byte av = i < a.length ? a[i] : 0;
            byte bv = i < b.length ? b[i] : 0;
            diff |= av ^ bv;
        }
        return diff == 0;
    }

    private static Map<String, String> query(String raw) {
        if (raw == null || raw.isEmpty()) return Collections.emptyMap();
        Map<String, String> result = new HashMap<>();
        for (String pair : raw.split("&")) {
            int equals = pair.indexOf('=');
            String key = equals < 0 ? pair : pair.substring(0, equals);
            String value = equals < 0 ? "" : pair.substring(equals + 1);
            result.put(decode(key), decode(value));
        }
        return result;
    }

    private static String decode(String value) {
        try { return URLDecoder.decode(value, StandardCharsets.UTF_8.name()); }
        catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
        catch (IllegalArgumentException malformed) { return value; }
    }

    private static float[] parseQuad(String raw) {
        if (raw == null) throw new IllegalArgumentException("missing quad");
        String[] values = raw.split(",");
        if (values.length != 8) throw new IllegalArgumentException("quad needs 8 values");
        float[] result = new float[8];
        for (int i = 0; i < 8; i++) result[i] = Float.parseFloat(values[i]);
        Homography.inverseForQuad(result);
        return result;
    }

    private static int integer(String value, int fallback) {
        try { return Integer.parseInt(value); } catch (Exception ignored) { return fallback; }
    }

    private static float number(String value, float fallback) {
        try { return Float.parseFloat(value); } catch (Exception ignored) { return fallback; }
    }
}
