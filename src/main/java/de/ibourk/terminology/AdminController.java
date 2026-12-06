package de.ibourk.terminology;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Reloads the release folder without a restart. Not registered unless terminology.admin-reload-enabled is true; it has no authentication. */
@RestController
@RequestMapping("/admin")
@ConditionalOnProperty(name = "terminology.admin-reload-enabled", havingValue = "true")
class AdminController {
    private final TerminologyRegistry registry;

    AdminController(TerminologyRegistry registry) {
        this.registry = registry;
    }

    @PostMapping("/reload")
    Map<String, Object> reload() {
        TerminologyStore store;
        try {
            store = registry.reload();
        } catch (IOException | RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Reload failed, the previous content is still served: " + e.getMessage(), e);
        }
        Map<String, Object> counts = new LinkedHashMap<>();
        store.codeSystems().forEach(c -> counts.put(c.id(), c.concepts().size()));
        counts.put("valueSets", store.valueSets().size());
        counts.put("conceptMaps", store.conceptMaps().size());
        return counts;
    }
}
