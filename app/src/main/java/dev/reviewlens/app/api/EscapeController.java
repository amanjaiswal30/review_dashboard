package dev.reviewlens.app.api;

import dev.reviewlens.app.escape.EscapeService;
import dev.reviewlens.app.escape.EscapeStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Findings people ignored or dismissed that a later bug fix suggests were right. */
@RestController
@RequestMapping("/api/escapes")
public class EscapeController {

    private final EscapeStore store;
    private final EscapeService service;

    public EscapeController(EscapeStore store, EscapeService service) {
        this.store = store;
        this.service = service;
    }

    @GetMapping
    public List<EscapeStore.EscapeRow> escapes(@RequestParam(defaultValue = "90") int days) {
        return store.escapes(Math.max(1, Math.min(days, 365)));
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        EscapeService.RunResult r = service.lastRun();
        return r == null ? Map.of("status", "not run yet") : Map.of("lastRun", r);
    }

    /** Runs escape detection now, in the background. */
    @PostMapping("/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> run() {
        Thread t = new Thread(service::run, "escape-run");
        t.setDaemon(true);
        t.start();
        return Map.of("status", "started");
    }
}
