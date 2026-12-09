package dev.reviewlens.app.api;

import dev.reviewlens.app.digest.Digest;
import dev.reviewlens.app.digest.DigestService;
import dev.reviewlens.app.gate.GatePolicy;
import dev.reviewlens.app.gate.GateService;
import dev.reviewlens.app.gate.GateStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class GateController {

    private final GateService gates;
    private final DigestService digest;

    public GateController(GateService gates, DigestService digest) {
        this.gates = gates;
        this.digest = digest;
    }

    /** Gate policies as configured (dry-run, repos, thresholds). */
    @GetMapping("/api/gates")
    public Map<String, GatePolicy> policies() {
        return gates.policies();
    }

    /** Latest decision of each gate for one PR. */
    @GetMapping("/api/prs/{id}/gates")
    public List<GateStore.Stored> forPr(@PathVariable("id") long id) {
        return gates.decisions(id);
    }

    @GetMapping("/api/digest/preview")
    public Map<String, Object> preview() {
        Digest d = digest.build();
        return Map.of("digest", d, "settings", digest.settings());
    }

    @PostMapping("/api/digest/send")
    public Map<String, String> send() {
        return digest.send();
    }
}
