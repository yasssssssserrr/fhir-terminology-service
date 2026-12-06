package de.ibourk.terminology;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.ValueSet;

/** Everything the service answers from, held in memory and never changed after startup. */
public record TerminologyStore(List<CodeSystemData> codeSystems, List<ValueSet> valueSets, List<ConceptMap> conceptMaps) {

    /** One code system: its identity and its concepts (code to display, sorted by code). */
    public record CodeSystemData(String id, String url, String name, String title, String version, String description,
                                 String copyright, Map<String, String> concepts) {}

    public Optional<CodeSystemData> codeSystem(String url) {
        return codeSystems.stream().filter(c -> c.url().equals(url)).findFirst();
    }

    public Optional<CodeSystemData> codeSystemById(String id) {
        return codeSystems.stream().filter(c -> c.id().equals(id)).findFirst();
    }

    public Optional<ValueSet> valueSet(String url) {
        return valueSets.stream().filter(v -> v.getUrl().equals(url)).findFirst();
    }

    public Optional<ValueSet> valueSetById(String id) {
        return valueSets.stream().filter(v -> v.getIdElement().getIdPart().equals(id)).findFirst();
    }

    public Optional<ConceptMap> conceptMap(String url) {
        return conceptMaps.stream().filter(c -> c.getUrl().equals(url)).findFirst();
    }

    public Optional<ConceptMap> conceptMapById(String id) {
        return conceptMaps.stream().filter(c -> c.getIdElement().getIdPart().equals(id)).findFirst();
    }
}
