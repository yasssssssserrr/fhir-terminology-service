package de.ibourk.terminology.fhir;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.exceptions.UnprocessableEntityException;
import de.ibourk.terminology.TerminologyRegistry;
import de.ibourk.terminology.TerminologyStore;
import de.ibourk.terminology.TerminologyStore.CodeSystemData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent;
import org.hl7.fhir.r4.model.ConceptMap.SourceElementComponent;
import org.hl7.fhir.r4.model.ConceptMap.TargetElementComponent;
import org.hl7.fhir.r4.model.Enumerations.ConceptMapEquivalence;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;
import org.hl7.fhir.r4.model.ValueSet;
import org.hl7.fhir.r4.model.ValueSet.ConceptSetComponent;
import org.hl7.fhir.r4.model.ValueSet.ConceptSetFilterComponent;

/** The operations, on the current store. Errors are HAPI exceptions, which the server turns into OperationOutcomes. */
public class TerminologyOperations {
    /** Without a count, an expansion larger than this is refused instead of returned whole. */
    static final int MAX_UNPAGED_EXPANSION = 1000;

    private final TerminologyRegistry registry;

    public TerminologyOperations(TerminologyRegistry registry) {
        this.registry = registry;
    }

    private TerminologyStore store() {
        return registry.store();
    }

    private record Entry(String system, String version, String code, String display) {}

    // ---- ValueSet/$expand

    public ValueSet expand(ValueSet valueSet, String filter, Integer count, Integer offset) {
        if ((count != null && count < 0) || (offset != null && offset < 0)) {
            throw new InvalidRequestException("count and offset must not be negative");
        }
        List<Entry> entries = entries(valueSet).stream()
                .filter(e -> filter == null || matchesText(e, filter))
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
        if (count != null) expansion.addParameter().setName("count").setValue(new IntegerType(count));
        for (Entry e : entries.subList(from, to)) {
            expansion.addContains().setSystem(e.system()).setVersion(e.version()).setCode(e.code()).setDisplay(e.display());
        }
        return result;
    }

    /** The union of the includes, minus whatever any exclude selects; each concept once. */
    private List<Entry> entries(ValueSet valueSet) {
        var compose = valueSet.getCompose();
        Map<String, Entry> selected = new LinkedHashMap<>();
        for (ConceptSetComponent include : compose.getInclude()) {
            if (!include.getValueSet().isEmpty()) {
                throw new UnprocessableEntityException("compose.include.valueSet is not supported");
            }
            CodeSystemData cs = codeSystem(include);
            List<Predicate> filters = filters(include);
            Iterable<Map.Entry<String, String>> candidates = include.getConcept().isEmpty() ? cs.concepts().entrySet()
                    : include.getConcept().stream().filter(c -> cs.concepts().containsKey(c.getCode()))
                            .map(c -> Map.entry(c.getCode(), cs.concepts().get(c.getCode()))).toList();
            for (var candidate : candidates) {
                if (filters.stream().allMatch(f -> f.test(candidate.getKey(), candidate.getValue()))) {
                    selected.putIfAbsent(cs.url() + "|" + candidate.getKey(),
                            new Entry(cs.url(), cs.version(), candidate.getKey(), candidate.getValue()));
                }
            }
        }
        List<Exclusion> exclusions = new ArrayList<>();
        for (ConceptSetComponent exclude : compose.getExclude()) exclusions.add(exclusion(exclude));
        return selected.values().stream()
                .filter(e -> exclusions.stream().noneMatch(x -> x.matches(e.system(), e.code(), e.display()))).toList();
    }

    private CodeSystemData codeSystem(ConceptSetComponent set) {
        return store().codeSystem(set.getSystem()).orElseThrow(() ->
                new UnprocessableEntityException("Unknown code system " + set.getSystem()));
    }

    private interface Predicate {
        boolean test(String code, String display);
    }

    /** What an exclude (or an include, for membership) selects: a system, optionally listed codes, optionally filters. */
    private record Exclusion(String system, List<String> codes, List<Predicate> filters) {
        boolean matches(String system, String code, String display) {
            return this.system.equals(system) && (codes.isEmpty() || codes.contains(code))
                    && filters.stream().allMatch(f -> f.test(code, display));
        }
    }

    private Exclusion exclusion(ConceptSetComponent set) {
        if (!set.getValueSet().isEmpty()) {
            throw new UnprocessableEntityException("compose.exclude.valueSet is not supported");
        }
        return new Exclusion(set.getSystem(), set.getConcept().stream().map(c -> c.getCode()).toList(), filters(set));
    }

    /** Filters on property code or display with op = or regex; a regex must match the whole value. */
    private static List<Predicate> filters(ConceptSetComponent set) {
        List<Predicate> predicates = new ArrayList<>();
        for (ConceptSetFilterComponent filter : set.getFilter()) {
            String property = filter.getProperty();
            if (!"code".equals(property) && !"display".equals(property)) {
                throw new UnprocessableEntityException("Filter property '" + property
                        + "' is not supported; only code and display (no properties or hierarchy are loaded)");
            }
            boolean onCode = "code".equals(property);
            String value = filter.getValue();
            switch (filter.getOp() == null ? "" : filter.getOp().toCode()) {
                case "=" -> predicates.add((code, display) -> value.equals(onCode ? code : display));
                case "regex" -> {
                    Pattern pattern;
                    try {
                        pattern = Pattern.compile(value);
                    } catch (PatternSyntaxException e) {
                        throw new UnprocessableEntityException("Invalid regular expression '" + value + "': " + e.getDescription());
                    }
                    predicates.add((code, display) -> pattern.matcher(onCode ? code : display).matches());
                }
                default -> throw new UnprocessableEntityException("Filter operator '"
                        + (filter.getOp() == null ? "" : filter.getOp().toCode())
                        + "' is not supported; only = and regex (no hierarchy is loaded)");
            }
        }
        return predicates;
    }

    private static boolean matchesText(Entry entry, String filter) {
        String needle = filter.toLowerCase();
        return entry.code().toLowerCase().contains(needle) || entry.display().toLowerCase().contains(needle);
    }

    // ---- ValueSet/$validate-code

    public Parameters validateCode(ValueSet valueSet, String system, String code, String display) {
        requireCoding(system, code);
        Optional<String> known = memberDisplay(valueSet, system, code);
        String where = "in the value set '" + valueSet.getUrl() + "'";
        return validationResult(known, system, code, display, where);
    }

    private Optional<String> memberDisplay(ValueSet valueSet, String system, String code) {
        Optional<String> display = store().codeSystem(system).map(cs -> cs.concepts().get(code));
        if (display.isEmpty()) return Optional.empty();
        boolean included = false;
        for (ConceptSetComponent include : valueSet.getCompose().getInclude()) {
            if (!include.getValueSet().isEmpty()) {
                throw new UnprocessableEntityException("compose.include.valueSet is not supported");
            }
            if (new Exclusion(include.getSystem(), include.getConcept().stream().map(c -> c.getCode()).toList(),
                    filters(include)).matches(system, code, display.get())) {
                included = true;
            }
        }
        if (!included) return Optional.empty();
        for (ConceptSetComponent exclude : valueSet.getCompose().getExclude()) {
            if (exclusion(exclude).matches(system, code, display.get())) return Optional.empty();
        }
        return display;
    }

    // ---- CodeSystem/$validate-code

    public Parameters validateCodeInSystem(String system, String code, String display) {
        requireCoding(system, code);
        CodeSystemData cs = store().codeSystem(system).orElseThrow(() ->
                new ResourceNotFoundException("Unknown code system " + system));
        return validationResult(Optional.ofNullable(cs.concepts().get(code)), system, code, display,
                "in the code system '" + system + "' (" + cs.version() + ")");
    }

    private static Parameters validationResult(Optional<String> known, String system, String code, String display, String where) {
        Parameters out = new Parameters();
        if (known.isEmpty()) {
            out.addParameter("result", false);
            out.addParameter("message", "The code '" + code + "' from system '" + system + "' is not " + where);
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

    private static void requireCoding(String system, String code) {
        if (system == null || code == null) {
            throw new InvalidRequestException("system and code (or coding) are required");
        }
    }

    private static String normalise(String text) {
        return text.trim().replaceAll("\\s+", " ");
    }

    // ---- CodeSystem/$lookup

    public Parameters lookup(String system, String code) {
        requireCoding(system, code);
        CodeSystemData cs = store().codeSystem(system).orElseThrow(() ->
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

    /**
     * Forward: the code is a source code and the matches are target codes. With reverse, the code is a target code and the
     * matches are source codes, with the equivalence turned around. targetSystem always restricts the system of the matches.
     */
    public Parameters translate(List<ConceptMap> maps, String system, String code, String targetSystem, boolean reverse) {
        requireCoding(system, code);
        Parameters out = new Parameters();
        int matches = 0;
        for (ConceptMap map : maps) {
            for (ConceptMapGroupComponent group : map.getGroup()) {
                String from = reverse ? group.getTarget() : group.getSource();
                String to = reverse ? group.getSource() : group.getTarget();
                if (!system.equals(from) || (targetSystem != null && !targetSystem.equals(to))) continue;
                for (SourceElementComponent element : group.getElement()) {
                    for (TargetElementComponent target : element.getTarget()) {
                        String fromCode = reverse ? target.getCode() : element.getCode();
                        if (!code.equals(fromCode)) continue;
                        out.addParameter(match(map, group, element, target, to, reverse));
                        matches++;
                    }
                }
            }
        }
        out.getParameter().add(0, new ParametersParameterComponent().setName("result").setValue(new BooleanType(matches > 0)));
        if (matches == 0) {
            out.getParameter().add(1, new ParametersParameterComponent().setName("message").setValue(new StringType(
                    "No mapping found for " + system + "#" + code + (targetSystem == null ? "" : " to " + targetSystem)
                            + (reverse ? " (reverse)" : ""))));
        }
        return out;
    }

    private ParametersParameterComponent match(ConceptMap map, ConceptMapGroupComponent group, SourceElementComponent element,
                                               TargetElementComponent target, String toSystem, boolean reverse) {
        var match = new ParametersParameterComponent().setName("match");
        ConceptMapEquivalence equivalence = target.hasEquivalence() ? target.getEquivalence() : null;
        if (equivalence != null) {
            if (reverse) equivalence = invert(equivalence);
            match.addPart().setName("equivalence").setValue(new CodeType(equivalence.toCode()));
        }
        String code = reverse ? element.getCode() : target.getCode();
        String display = reverse ? element.getDisplay() : target.getDisplay();
        if (display == null) {
            display = store().codeSystem(toSystem).map(cs -> cs.concepts().get(code)).orElse(null);
        }
        match.addPart().setName("concept").setValue(new Coding(toSystem, code, display));
        match.addPart().setName("source").setValue(new UriType(map.getUrl()));
        // not a part defined for $translate in R4: the mapping's comment, which carries the UCUM unit of the lab mappings
        if (target.hasComment()) match.addPart().setName("comment").setValue(new StringType(target.getComment()));
        return match;
    }

    private static ConceptMapEquivalence invert(ConceptMapEquivalence e) {
        return switch (e) {
            case WIDER -> ConceptMapEquivalence.NARROWER;
            case NARROWER -> ConceptMapEquivalence.WIDER;
            case SUBSUMES -> ConceptMapEquivalence.SPECIALIZES;
            case SPECIALIZES -> ConceptMapEquivalence.SUBSUMES;
            default -> e;
        };
    }
}
