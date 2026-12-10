package de.ibourk.terminology.load;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import de.ibourk.terminology.TerminologyStore.CodeSystemData;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.hl7.fhir.r4.model.CodeSystem;
import org.hl7.fhir.r4.model.ConceptMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * Compares the output of BabelFSH (babelfsh/*.babelfsh.fsh, converted in CI) with what this service reads from the
 * same files. Runs only with -Dbabelfsh.output=folder. Every difference is listed and must equal the expected list,
 * so a change on either side fails the test. See docs/BABELFSH.md.
 */
@EnabledIfSystemProperty(named = "babelfsh.output", matches = ".+")
class BabelFshComparisonTest {
    private static final FhirContext FHIR = FhirContext.forR4Cached();
    private static final Path CLAML = Path.of("src/test/resources/release/icd10gm/icd10gm-fixture-claml.xml");
    private static final Path LAB_CSV = Path.of("src/main/resources/terminology/local-to-loinc.csv");

    private final Path output = Path.of(System.getProperty("babelfsh.output", ""));

    @Test
    void icd10gmCodeSystem(@TempDir Path release) throws IOException {
        Files.createDirectories(release.resolve("icd10gm"));
        Files.copy(CLAML, release.resolve("icd10gm/fixture.xml"));
        CodeSystemData served = TerminologyLoader.load(release).codeSystem(TerminologyLoader.ICD10GM).orElseThrow();
        CodeSystem babel = read(CodeSystem.class, output.resolve("cs-icd-10-gm.json"));

        List<String> diffs = new ArrayList<>();
        compare(diffs, "url", served.url(), babel.getUrl());
        compare(diffs, "version", served.version(), babel.getVersion());
        compare(diffs, "name", served.name(), babel.getName());
        compare(diffs, "title", served.title(), babel.getTitle());
        compare(diffs, "status", "active", babel.getStatus().toCode()); // CodeSystemProvider always serves active
        compare(diffs, "copyright", served.copyright(), babel.getCopyright());

        Map<String, String> babelDisplays = new TreeMap<>();
        babel.getConcept().forEach(c -> babelDisplays.put(c.getCode(), c.getDisplay()));
        for (String code : union(served.concepts().keySet(), babelDisplays.keySet())) {
            compare(diffs, "display of " + code, served.concepts().get(code), babelDisplays.get(code));
        }
        for (var c : babel.getConcept()) {
            if (c.hasDefinition()) diffs.add("definition of " + c.getCode() + ": service none, BabelFSH '" + c.getDefinition() + "'");
            for (var p : c.getProperty()) {
                diffs.add("property " + p.getCode() + " of " + c.getCode() + ": service none, BabelFSH '"
                        + p.getValue().primitiveValue() + "'");
            }
        }
        report("ICD-10-GM", diffs);

        assertThat(diffs).containsExactlyInAnyOrder(
                "display of IV: service none, BabelFSH 'Fixture Kapitel'",
                "display of E11.9: service 'Fixture Kode mit Verweis und Zeilenumbruch', BabelFSH 'Fixture Kode mit und Zeilenumbruch'",
                "definition of IV: service none, BabelFSH 'Fixture Kapitel'",
                "definition of E11: service none, BabelFSH 'Fixture Kategorie'",
                "definition of E11.9: service none, BabelFSH 'Fixture Kode mit und Zeilenumbruch'",
                "property kind of IV: service none, BabelFSH 'chapter'",
                "property child of IV: service none, BabelFSH 'E11'",
                "property kind of E11: service none, BabelFSH 'category'",
                "property child of E11: service none, BabelFSH 'E11.9'",
                "property parent of E11: service none, BabelFSH 'IV'",
                "property inclusion of E11: service none, BabelFSH 'Nicht der bevorzugte Text'",
                "property kind of E11.9: service none, BabelFSH 'category'",
                "property parent of E11.9: service none, BabelFSH 'E11'");
    }

    @Test
    void localLabToLoincConceptMap() throws IOException {
        ConceptMap served;
        try (Reader in = Files.newBufferedReader(LAB_CSV, StandardCharsets.UTF_8)) {
            served = LocalLabMap.read(in);
        }
        List<ConceptMap> babel = new ArrayList<>();
        try (Stream<Path> files = Files.list(output)) {
            for (Path p : files.filter(f -> f.getFileName().toString().startsWith("cm-")).sorted().toList()) {
                babel.add(read(ConceptMap.class, p));
            }
        }

        List<String> diffs = new ArrayList<>();
        if (babel.size() != 1) {
            diffs.add("resources: service 1 ConceptMap with " + served.getGroup().size() + " groups, BabelFSH "
                    + babel.size() + " ConceptMaps with " + babel.stream().mapToInt(m -> m.getGroup().size()).sum() + " groups");
        }
        Set<String> servedMappings = mappings(List.of(served), false);
        Set<String> babelMappings = mappings(babel, false);
        for (String m : union(servedMappings, babelMappings)) {
            if (!babelMappings.contains(m)) diffs.add("only in service: " + m);
            if (!servedMappings.contains(m)) diffs.add("only in BabelFSH: " + m);
        }
        Set<String> babelWithComments = mappings(babel, true);
        long commentDiffs = mappings(List.of(served), true).stream().filter(m -> !babelWithComments.contains(m)).count();
        if (commentDiffs > 0) {
            diffs.add("target comment differs in " + commentDiffs + " of " + servedMappings.size() + " mappings");
        }
        report("lab-to-LOINC", diffs);

        assertThat(servedMappings).hasSize(41);
        assertThat(diffs).containsExactlyInAnyOrder(
                "resources: service 1 ConceptMap with 4 groups, BabelFSH 4 ConceptMaps with 4 groups",
                "target comment differs in 41 of 41 mappings");
    }

    /** One line per mapping: group source and target, element code and display, target code and equivalence. */
    private static Set<String> mappings(List<ConceptMap> maps, boolean withComment) {
        Set<String> lines = new TreeSet<>();
        for (ConceptMap map : maps) {
            for (var g : map.getGroup()) {
                for (var e : g.getElement()) {
                    for (var t : e.getTarget()) {
                        lines.add(g.getSource() + "|" + e.getCode() + " '" + e.getDisplay() + "' -> " + g.getTarget() + "|"
                                + t.getCode() + " " + t.getEquivalence().toCode()
                                + (withComment ? " comment '" + t.getComment() + "'" : ""));
                    }
                }
            }
        }
        return lines;
    }

    private static void compare(List<String> diffs, String what, String service, String babel) {
        if (!Objects.equals(service, babel)) {
            diffs.add(what + ": service " + quote(service) + ", BabelFSH " + quote(babel));
        }
    }

    private static String quote(String s) {
        return s == null ? "none" : "'" + s + "'";
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> all = new TreeSet<>(a);
        all.addAll(b);
        return all;
    }

    private static void report(String what, List<String> diffs) {
        System.out.println("BabelFSH vs service, " + what + ": " + diffs.size() + " differences");
        diffs.forEach(d -> System.out.println("  " + d));
    }

    private static <T extends org.hl7.fhir.instance.model.api.IBaseResource> T read(Class<T> type, Path file)
            throws IOException {
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return FHIR.newJsonParser().parseResource(type, in); // BabelFSH writes R4B; these resources parse as R4
        }
    }
}
