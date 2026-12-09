package dev.reviewlens.app.api;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Lets browser refreshes on client-side routes (e.g. /prs/12) load the React app instead of a 404. */
@Controller
public class SpaForwardController {

    @GetMapping({"/plugins", "/prs/{id}", "/reviewers", "/reviewers/{id}", "/escapes", "/compare", "/replay"})
    public String forward() {
        return "forward:/index.html";
    }
}
