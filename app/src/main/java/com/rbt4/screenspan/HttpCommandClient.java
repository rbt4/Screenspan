package com.rbt4.screenspan;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public final class HttpCommandClient {
    private static final int MAX_RESPONSE_CHARS = 64 * 1024;

    private HttpCommandClient() {}

    public static String get(NsdLink.Endpoint endpoint, String path) throws Exception {
        if (endpoint == null) throw new IllegalStateException("TV is not connected");
        URI uri = URI.create(endpoint.baseUrl + path);
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setRequestProperty(ScreenSpanHttpServer.TOKEN_HEADER, endpoint.token);
        connection.setConnectTimeout(3500);
        connection.setReadTimeout(6000);
        connection.setUseCaches(false);
        try {
            int code = connection.getResponseCode();
            InputStream response = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            StringBuilder body = new StringBuilder();
            if (response != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(response, StandardCharsets.UTF_8))) {
                    char[] buffer = new char[2048];
                    int read;
                    while ((read = reader.read(buffer)) >= 0) {
                        if (body.length() + read > MAX_RESPONSE_CHARS) {
                            throw new IllegalStateException("TV response was unexpectedly large");
                        }
                        body.append(buffer, 0, read);
                    }
                }
            }
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("TV returned HTTP " + code + ": " + body);
            }
            return body.toString().trim();
        } finally {
            connection.disconnect();
        }
    }

    public static String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
