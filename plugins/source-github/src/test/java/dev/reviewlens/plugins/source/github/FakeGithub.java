package dev.reviewlens.plugins.source.github;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A tiny in-process GitHub GraphQL stand-in that answers from recorded JSON fixtures. */
final class FakeGithub implements AutoCloseable {

    final List<String> requests = new CopyOnWriteArrayList<>();
    final List<String> authHeaders = new CopyOnWriteArrayList<>();
    private final HttpServer server;
    volatile int forcedStatus = 0;

    FakeGithub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/graphql", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(body);
            authHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            int status = forcedStatus == 0 ? 200 : forcedStatus;
            byte[] out = status == 200 ? fixtureFor(body).getBytes(StandardCharsets.UTF_8) : new byte[0];
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, out.length == 0 ? -1 : out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        server.createContext("/api/v3/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("POST".equals(exchange.getRequestMethod())) {
                requests.add("POST " + path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                authHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
                byte[] created = "{\"id\":1}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(201, created.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(created);
                }
                return;
            }
            requests.add("REST " + path);
            authHeaders.add(exchange.getRequestHeaders().getFirst("Authorization"));
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("/pulls/(\\d+)/files$").matcher(path);
            java.util.regex.Matcher pr = java.util.regex.Pattern.compile("/pulls/(\\d+)$").matcher(path);
            String query = exchange.getRequestURI().getQuery();
            java.util.regex.Matcher pg = java.util.regex.Pattern.compile("(?:^|&)page=(\\d+)").matcher(query == null ? "" : query);
            boolean laterPage = pg.find() && Integer.parseInt(pg.group(1)) > 1;
            byte[] out = (m.find() ? (laterPage ? "[]" : fixtureOr("files-" + m.group(1) + ".json", "[]"))
                    : pr.find() ? fixtureOr("pr-" + pr.group(1) + ".json", "{}") : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        server.start();
    }

    URI endpoint() {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/api/graphql");
    }

    private static String fixtureFor(String requestBody) {
        if (requestBody.contains("states: MERGED")) {
            return fixture("fix-list.json");
        }
        if (requestBody.contains("pullRequest(number:")) {
            return "{\"data\":{\"repository\":{\"p1\":{\"id\":\"PR_1\"},\"p2\":{\"id\":\"PR_2\"},\"p99\":null}}}";
        }
        if (requestBody.contains("blame(path")) {
            return fixture("blame.json");
        }
        // Order matters: the detail query also contains "__typename".
        if (requestBody.contains("nodes(ids:")) {
            return fixture("detail.json");
        }
        if (requestBody.contains("commitType")) {
            return fixture("probe.json");
        }
        if (requestBody.contains("nameWithOwner")) {
            return fixture("repo.json");
        }
        if (requestBody.contains("pullRequests(first: 50")) {
            return fixture("list.json");
        }
        return "{\"errors\":[{\"message\":\"unexpected query\"}]}";
    }

    static String fixtureOr(String name, String fallback) {
        try (InputStream in = FakeGithub.class.getResourceAsStream("/github/" + name)) {
            return in == null ? fallback : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String fixture(String name) {
        try (InputStream in = FakeGithub.class.getResourceAsStream("/github/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
