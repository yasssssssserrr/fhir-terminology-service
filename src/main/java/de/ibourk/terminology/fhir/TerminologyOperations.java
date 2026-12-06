package de.ibourk.terminology.fhir;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.exceptions.UnprocessableEntityException;
import de.ibourk.terminology.TerminologyStore;
import de.ibourk.terminology.TerminologyStore.CodeSystemData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent;
import org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent;
import org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;
import org.hl7.fhir.r4.model.ValueSet;
import org.hl7.fhir.r4.model.ValueSet.ConceptSetComponent;
import org.hl7.fhir.r4.model.ValueSet.ValueSetExpansionContainsComponent;

/** The four operations, on the in-memory store. Errors are HAPI exceptions, which the server turns into OperationOutcomes. */
public class TerminologyOperations {
    /** Without a count, an expansion larger than this is refused instead of returned whole. */
    static final int MAX_UNPAGED_EXPANSION = 1000;

    private final TerminologyStore store;

    public TerminologyOperations(TerminologyStore store) {
        this.store = store;
    }

    private record Entry(String system, String version, String code, String display) {}

    // ---- ValueSet/$expand

    public ValueSet expand(ValueSet valueSet, String filter, Integer count, Integer offset) {
        if ((count != null && count < 0) || (offset != null && offset < 0)) {
            throw new InvalidRequestException("count and offset must not be negative");
        }
        List<Entry> entries = entries(valueSet).stream()
                .filter(e -> filter == null || matches(e, filter))
                .sorted(Comparator.comparing(Entry::system).thenComparing(Entry::code))
                .toList();
        int from = offset == null ? 0 : Math.min(offset, entries.size());
        if (count == null && entries.size() > MAX_UNPAGED_EXPANSION) {
            throw new UnprocessableEntityException("The expansion has " + entries.size() + " concepts, more than "
                    + MAX_UNPAGED_EXPANSION + "; request a page with count and offset");
        }
        int to = count == null ? entries.size() : (int) Math.min((long) from + count, entries.size());

        ValueSet result = valueSet.copy();
        var expansion = result.getExpansion();
        expansion.setIdentifier("urn:uuid:" + UUID.randomUUID()).setTimestamp(new Date());
        expansion.setTotal(entries.size()).setOffset(from);
        if (filter != null) expansion.addParameter().setName("filter").setValue(new StringType(filter));
        if (count != null) expansion.addParameter().setName("count").setValue(new org.hl7.fhir.r4.model.IntegerType(count));
        for (Entry e : entries.subList(from, to)) {
            ValueSetExpansionContainsComponent contains = expansion.addContains();
            contains.setSystem(e.system()).setVersion(e.version()).setCode(e.code()).setDisplay(e.display());
        }
        return result;
    }

    private List<Entry> entries(ValueSet valueSet) {
        var compose = valueSet.getCompose();
        if (!compose.getExclude().isEmpty()) {
            throw new UnprocessableEntityException("compose.exclude is not supported");
        }
        List<Entry> entries = new ArrayList<>();
        for (ConceptSetComponent include : compose.getInclude()) {
            if (!include.getValueSet().isEmpty() || !include.getFilter().isEmpty()) {
                throw new UnprocessableEntityException("compose.include.valueSet and compose.include.filter are not supported");
            }
            CodeSystemData cs = store.codeSystem(include.getSystem()).orElseThrow(() ->
                    new UnprocessableEntityException("Unknown code system " + include.getSystem()));
            if (include.getConcept().isEmpty()) {
                cs.concepts().forEach((code, display) -> entries.add(new Entry(cs.url(), cs.version(), code, display)));
            } else {
                for (var concept : include.getConcept()) {
                    String display = cs.concepts().get(concept.getCode());
                    if (display != null) entries.add(new Entry(cs.url(), cs.version(), concept.getCode(), display));
                }
            }
        }
        return entries;
    }

    private static boolean matches(Entry entry, String filter) {
        String needle = filter.toLowerCase();
        return entry.code().toLowerCase().contains(needle) || entry.display().toLowerCase().contains(needle);
    }

    // ---- ValueSet/$validate-code

    public Parameters validateCode(ValueSet valueSet, String system, String code, String display) {
        if (system == null || code == null) {
            throw new InvalidRequestException("system and code (or coding) are required");
        }
        Optional<String> known = memberDisplay(valueSet, system, code);
        Parameters out = new Parameters();
        if (known.isEmpty()) {
            out.addParameter("result", false);
            out.addParameter("message", "The code '" + code + "' from system '" + system + "' is not in the value set '"
                    + valueSet.getUrl() + "'");
            return out;
        }
        if (display != null && !normalise(display).equalsIgnoreCase(normalise(known.get()))) {
            out.addParameter("result", false);
            out.addParameter("message", "Wrong display '" + display + "' for " + system + "#" + code);
        } else {
            out.addParameter("result", true);
        }
        out.addParameter("display", known.get());
        return out;
    }

    private Optional<String> memberDisplay(ValueSet valueSet, String system, String code) {
        for (ConceptSetComponent include : valueSet.getCompose().getInclude()) {
            if (!system.equals(include.getSystem())) continue;
            boolean listed = include.getConcept().isEmpty()
                    || include.getConcept().stream().anyMatch(c -> code.equals(c.getCode()));
            if (!listed) continue;
            Optional<String> display = store.codeSystem(system).map(cs -> cs.concepts().get(code));
            if (display.isPresent()) return display;
        }
        return Optional.empty();
    }

    private static String normalise(String text) {
        return text.trim().replaceAll("\\s+", " ");
    }

    // ---- CodeSystem/$lookup

    public Parameters lookup(String system, String code) {
        if (system == null || code == null) {
            throw new InvalidRequestException("system and code (or coding) are required");
        }
        CodeSystemData cs = store.codeSystem(system).orElseThrow(() ->
                new ResourceNotFoundException("Unknown code system " + system));
        String display = cs.concepts().get(code);
        if (display == null) {
            throw new ResourceNotFoundException("Unable to find code '" + code + "' in " + system + " (" + cs.version() + ")");
        }
        Parameters out = new Parameters();
        out.addParameter("name", cs.title());
        out.addParameter("version", cs.version());
        out.addParameter("display", display);
        return out;
    }

    // ---- ConceptMap/$translate

    public Parameters translate(List<ConceptMap> maps, String system, String code, String targetSystem) {
        if (system == null || code == null) {
            throw new InvalidRequestException("system and code (or coding) are required");
        }
        Parameters out = new Parameters();
        int matches = 0;
        for (ConceptMap map : maps) {
            for (ConceptMapGroupComponent group : map.getGroup()) {
                if (!system.equals(group.getSource())) continue;
                if (targetSystem != null && !targetSystem.equals(group.getTarget())) continue;
                for (SourceElementComponent element : group.getElement()) {
                    if (!code.equals(element.getCode())) continue;
                    for (TargetElementComponent target : element.getTarget()) {
                        var match = out.addParameter().setName("match");
                        if (target.hasEquivalence()) {
                            match.addPart().setName("equivalence").setValue(new CodeType(target.getEquivalence().toCode()));
                        }
                        match.addPart().setName("concept").setValue(
                                new Coding(group.getTarget(), target.getCode(), targetDisplay(group, target)));
                        match.addPart().setName("source").setValue(new UriType(map.getUrl()));
                        matches++;
                    }
                }
            }
        }
        out.getParameter().add(0, new Parameters.ParametersParameterComponent().setName("result")
                .setValue(new BooleanType(matches > 0)));
        if (matches == 0) {
            out.getParameter().add(1, new Parameters.ParametersParameterComponent().setName("message")
                    .setValue(new StringType("No mapping found for " + system + "#" + code
                            + (targetSystem == null ? "" : " to " + targetSystem))));
        }
        return out;
    }

    private String targetDisplay(ConceptMapGroupComponent group, TargetElementComponent target) {
        if (target.hasDisplay()) return target.getDisplay();
        return store.codeSystem(group.getTarget()).map(cs -> cs.concepts().get(target.getCode())).orElse(null);
    }
}
