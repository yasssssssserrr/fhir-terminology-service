package de.ibourk.terminology.fhir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ca.uhn.fhir.rest.server.exceptions.UnprocessableEntityException;
import de.ibourk.terminology.TerminologyRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.ValueSet;
import org.hl7.fhir.r4.model.ValueSet.ConceptSetComponent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The value set evaluation and the release loading, without HTTP. */
class TerminologyOperationsTest {
    private static final String ICD = "http://fhir.de/CodeSystem/bfarm/icd-10-gm";
    private static final String LOINC = "http://loinc.org";
    private static TerminologyOperations operations;

    @BeforeAll
    static void sampleOperations() throws IOException {
        operations = new TerminologyOperations(new TerminologyRegistry(null));
    }

    private static ValueSet valueSet(ConceptSetComponent include) {
        ValueSet vs = new ValueSet();
        vs.setUrl("http://example.org/vs");
        vs.getCompose().addInclude(include);
        return vs;
    }

    private static ConceptSetComponent include(String system) {
        return new ConceptSetComponent().setSystem(system);
    }

    private static ConceptSetComponent withFilter(ConceptSetComponent set, String property, String op, String value) {
        set.addFilter().setProperty(property).setOp(ValueSet.FilterOperator.fromCode(op)).setValue(value);
        return set;
    }

    private static List<String> codes(ValueSet expanded) {
        return expanded.getExpansion().getContains().stream().map(c -> c.getCode()).toList();
    }

    private static String result(Parameters p) {
        return p.getParameter("result").getValue().primitiveValue();
    }

    @Test
    void regexFilterOnCodeMatchesTheWholeCode() {
        var vs = valueSet(withFilter(include(ICD), "code", "regex", "^N18(\\..*)?$"));
        assertThat(codes(operations.expand(vs, null, null, null)))
                .containsExactly("N18.1", "N18.2", "N18.3", "N18.4", "N18.5", "N18.80", "N18.89", "N18.9");
        // a regex that is only a prefix does not match: the whole value must match
        var prefix = valueSet(withFilter(include(ICD), "code", "regex", "N18"));
        assertThat(codes(operations.expand(prefix, null, null, null))).isEmpty();
    }

    @Test
    void equalsFilterOnDisplayAndTwoFiltersAreAnded() {
        var vs = valueSet(withFilter(include(ICD), "display", "=", "Hyperkaliämie"));
        assertThat(codes(operations.expand(vs, null, null, null))).containsExactly("E87.5");
        var both = withFilter(withFilter(include(ICD), "code", "regex", "E87\\..*"), "display", "regex", ".*kaliämie");
        assertThat(codes(operations.expand(valueSet(both), null, null, null))).containsExactly("E87.5", "E87.6");
    }

    @Test
    void excludeSubtractsListedConceptsAndFilteredConcepts() {
        var vs = valueSet(withFilter(include(ICD), "code", "regex", "^N18\\..*"));
        vs.getCompose().addExclude().setSystem(ICD).addConcept().setCode("N18.9");
        withFilter(vs.getCompose().addExclude().setSystem(ICD), "code", "regex", "^N18\\.8.*");
        assertThat(codes(operations.expand(vs, null, null, null))).containsExactly("N18.1", "N18.2", "N18.3", "N18.4", "N18.5");
    }

    @Test
    void validateCodeHonoursFiltersAndExcludes() {
        var vs = valueSet(withFilter(include(ICD), "code", "regex", "^N18\\..*"));
        withFilter(vs.getCompose().addExclude().setSystem(ICD), "code", "regex", "^N18\\.8.*");
        assertThat(result(operations.validateCode(vs, ICD, "N18.3", null))).isEqualTo("true");
        assertThat(result(operations.validateCode(vs, ICD, "N18.80", null))).isEqualTo("false");
        assertThat(result(operations.validateCode(vs, ICD, "E87.5", null))).isEqualTo("false");
    }

    @Test
    void unsupportedFilterOperatorsPropertiesAndRegexesAreRefused() {
        assertThatThrownBy(() -> operations.expand(valueSet(withFilter(include(ICD), "code", "is-a", "N18")), null, null, null))
                .isInstanceOf(UnprocessableEntityException.class).hasMessageContaining("is-a");
        assertThatThrownBy(() -> operations.expand(valueSet(withFilter(include(ICD), "parent", "=", "N18")), null, null, null))
                .isInstanceOf(UnprocessableEntityException.class).hasMessageContaining("parent");
        assertThatThrownBy(() -> operations.expand(valueSet(withFilter(include(ICD), "code", "regex", "(")), null, null, null))
                .isInstanceOf(UnprocessableEntityException.class).hasMessageContaining("regular expression");
        var byValueSet = valueSet(include(ICD));
        byValueSet.getCompose().getIncludeFirstRep().addValueSet("http://example.org/other");
        assertThatThrownBy(() -> operations.expand(byValueSet, null, null, null))
                .isInstanceOf(UnprocessableEntityException.class);
    }

    @Test
    void codeSystemValidateCodeDistinguishesCodeDisplayAndSystem() {
        assertThat(result(operations.validateCodeInSystem(LOINC, "2339-0", "glucose [mass/volume]  in blood"))).isEqualTo("true");
        assertThat(result(operations.validateCodeInSystem(LOINC, "2339-0", "Other"))).isEqualTo("false");
        assertThat(result(operations.validateCodeInSystem(LOINC, "0000-0", null))).isEqualTo("false");
        assertThatThrownBy(() -> operations.validateCodeInSystem("http://example.org/x", "1", null))
                .isInstanceOf(ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException.class);
        assertThatThrownBy(() -> operations.validateCodeInSystem(LOINC, null, null))
                .isInstanceOf(ca.uhn.fhir.rest.server.exceptions.InvalidRequestException.class);
    }

    // ---- release loading and reload

    private static void writeLoinc(Path dir, int concepts) throws IOException {
        Files.createDirectories(dir.resolve("loinc"));
        StringBuilder csv = new StringBuilder("LOINC_NUM,COMPONENT,LONG_COMMON_NAME,STATUS\n");
        IntStream.range(0, concepts).forEach(i -> csv.append(i).append("-0,Component ").append(i)
                .append(",\"Fixture concept ").append(i).append("\",ACTIVE\n"));
        Files.writeString(dir.resolve("loinc/Loinc.csv"), csv, StandardCharsets.UTF_8);
    }

    @Test
    void anExpansionOverTheLimitNeedsACountAndPagingWorks(@TempDir Path dir) throws IOException {
        writeLoinc(dir, TerminologyOperations.MAX_UNPAGED_EXPANSION + 1);
        var ops = new TerminologyOperations(new TerminologyRegistry(dir));
        var all = valueSet(include(LOINC));
        assertThatThrownBy(() -> ops.expand(all, null, null, null))
                .isInstanceOf(UnprocessableEntityException.class).hasMessageContaining("count");
        ValueSet page = ops.expand(all, null, 5, 1000);
        assertThat(page.getExpansion().getTotal()).isEqualTo(1001);
        assertThat(page.getExpansion().getContains()).hasSize(1);
    }

    @Test
    void aLargeLoincFileIsLoadedRowByRow(@TempDir Path dir) throws IOException {
        writeLoinc(dir, 200_000);
        var registry = new TerminologyRegistry(dir);
        var loinc = registry.store().codeSystem(LOINC).orElseThrow();
        assertThat(loinc.concepts()).hasSize(200_000);
        assertThat(loinc.concepts().get("199999-0")).isEqualTo("Fixture concept 199999");
    }

    @Test
    void reloadSwapsTheStoreAndAFailedReloadKeepsTheOldOne(@TempDir Path dir) throws IOException {
        writeLoinc(dir, 1);
        var registry = new TerminologyRegistry(dir);
        var before = registry.store();
        assertThat(before.codeSystem(LOINC).orElseThrow().concepts()).hasSize(1);

        writeLoinc(dir, 3);
        registry.reload();
        assertThat(registry.store().codeSystem(LOINC).orElseThrow().concepts()).hasSize(3);
        assertThat(before.codeSystem(LOINC).orElseThrow().concepts()).hasSize(1); // the old store is unchanged

        Files.createDirectories(dir.resolve("icd10gm"));
        Files.writeString(dir.resolve("icd10gm/broken.xml"), "<ClaML><Class");
        var current = registry.store();
        org.assertj.core.api.Assertions.assertThatThrownBy(registry::reload).isInstanceOf(IOException.class);
        assertThat(registry.store()).isSameAs(current);
    }
}
