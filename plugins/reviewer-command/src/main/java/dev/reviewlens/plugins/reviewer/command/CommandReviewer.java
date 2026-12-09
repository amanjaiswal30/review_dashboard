package dev.reviewlens.plugins.reviewer.command;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.reviewlens.core.model.Finding;
import dev.reviewlens.core.model.Severity;
import dev.reviewlens.core.port.HealthReport;
import dev.reviewlens.core.port.ReplayInput;
import dev.reviewlens.core.port.ReplayableReviewer;
import dev.reviewlens.core.util.Text;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs an external command per PR. Input on stdin:
 * <pre>{"repo":"o/r","number":12,"title":"...","body":"...","files":[{"path":"a.java","status":"modified","patch":"@@ ..."}]}</pre>
 * Output on stdout, either an array or {@code {"findings":[...]}}, each item:
 * <pre>{"path":"a.java","line":42,"severity":"high","category":"bug","summary":"..."}</pre>
 * Non-zero exit or unparseable output fails that PR (the run records the error and moves on).
 */
public final class CommandReviewer implements ReplayableReviewer {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_OUTPUT = 2_000_000;

    private final String id;
    private final List<String> command;
    private final Map<String, String> env;
    private final File workingDir;
    private final Duration timeout;
    private final int maxInputChars;

    public CommandReviewer(String id, List<String> command, Map<String, String> env, File workingDir, Duration timeout,
                           int maxInputChars) {
        this.id = id;
        this.command = List.copyOf(command);
        this.env = Map.copyOf(env);
        this.workingDir = workingDir;
        this.timeout = timeout;
        this.maxInputChars = maxInputChars;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public List<Finding> replay(ReplayInput in) {
        byte[] input = input(in).getBytes(StandardCharsets.UTF_8);
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.environment().putAll(env);
        if (workingDir != null) {
            pb.directory(workingDir);
        }
        Process p;
        try {
            p = pb.start();
        } catch (IOException e) {
            throw new IllegalStateException("cannot start " + command.get(0) + ": " + e.getMessage(), e);
        }
        Thread writer = new Thread(() -> {
            try (OutputStream os = p.getOutputStream()) {
                os.write(input);
            } catch (IOException ignored) {
                // the command may exit without reading everything; its exit code tells us more
            }
        }, "replay-stdin");
        writer.setDaemon(true);
        writer.start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Thread outReader = pump(p.getInputStream(), out);
        Thread errReader = pump(p.getErrorStream(), err);
        try {
            if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("timed out after " + timeout.toSeconds() + "s");
            }
            outReader.join(5000);
            errReader.join(5000);
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
        if (p.exitValue() != 0) {
            String msg = err.toString(StandardCharsets.UTF_8).strip();
            throw new IllegalStateException("exit code " + p.exitValue() + (msg.isEmpty() ? "" : ": " + Text.summary(msg, 300)));
        }
        return parse(out.toString(StandardCharsets.UTF_8), in.number());
    }

    String input(ReplayInput in) {
        ObjectNode root = JSON.createObjectNode();
        root.put("repo", in.repo().fullName());
        root.put("number", in.number());
        root.put("title", in.title());
        root.put("body", in.body());
        ArrayNode files = root.putArray("files");
        int budget = maxInputChars;
        int truncated = 0;
        for (ReplayInput.FileDiff f : in.files()) {
            String patch = f.patch() == null ? "" : f.patch();
            if (patch.length() > budget) {
                patch = patch.substring(0, Math.max(0, budget));
                truncated++;
            }
            budget -= patch.length();
            files.addObject().put("path", f.path()).put("status", f.status()).put("patch", patch);
        }
        root.put("truncatedFiles", truncated);
        return root.toString();
    }

    List<Finding> parse(String stdout, int prNumber) {
        JsonNode root;
        try {
            root = JSON.readTree(stdout.isBlank() ? "[]" : stdout);
        } catch (IOException e) {
            throw new IllegalStateException("output is not JSON: " + Text.summary(stdout.strip(), 200));
        }
        JsonNode items = root.isArray() ? root : root.path("findings");
        if (!items.isArray()) {
            throw new IllegalStateException("output must be a JSON array or {\"findings\": [...]}");
        }
        List<Finding> findings = new ArrayList<>();
        int i = 0;
        for (JsonNode n : items) {
            String summary = first(n, "summary", "message", "body", "title");
            if (summary == null || summary.isBlank()) {
                continue;
            }
            String path = first(n, "path", "file", "filename");
            Integer line = n.hasNonNull("line") && n.get("line").canConvertToInt() ? n.get("line").asInt() : null;
            findings.add(new Finding(id, "replay-" + prNumber + "-" + (i++), null, path, line, severity(first(n, "severity", "level")),
                    first(n, "category", "type"), Text.summary(summary, 500), "", false, null));
        }
        return findings;
    }

    private static String first(JsonNode n, String... keys) {
        for (String k : keys) {
            if (n.hasNonNull(k)) {
                return n.get(k).asText();
            }
        }
        return null;
    }

    static Severity severity(String s) {
        if (s == null) {
            return Severity.UNKNOWN;
        }
        switch (s.trim().toLowerCase(Locale.ROOT)) {
            case "critical": case "blocker": return Severity.CRITICAL;
            case "high": case "major": case "error": return Severity.HIGH;
            case "medium": case "moderate": case "warning": case "warn": return Severity.MEDIUM;
            case "low": case "minor": case "info": case "nit": case "notice": return Severity.LOW;
            default: return Severity.UNKNOWN;
        }
    }

    private static Thread pump(InputStream in, ByteArrayOutputStream sink) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[8192];
            try (in) {
                int r;
                while ((r = in.read(buf)) != -1) {
                    if (sink.size() < MAX_OUTPUT) {
                        sink.write(buf, 0, Math.min(r, MAX_OUTPUT - sink.size()));
                    }
                }
            } catch (IOException ignored) {
                // process went away
            }
        }, "replay-pump");
        t.setDaemon(true);
        t.start();
        return t;
    }

    @Override
    public HealthReport check() {
        String exe = command.get(0);
        if (exe.contains("/") || exe.contains("\\")) {
            File f = new File(workingDir != null && !new File(exe).isAbsolute() ? new File(workingDir, exe).getPath() : exe);
            if (!f.exists()) {
                return HealthReport.fail("command not found: " + exe);
            }
        }
        return HealthReport.ok("runs " + String.join(" ", command));
    }
}
