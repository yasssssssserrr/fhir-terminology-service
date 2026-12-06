package de.ibourk.terminology.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.hl7.fhir.r4.model.CapabilityStatement;
import org.hl7.fhir.r4.model.CodeSystem;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.ValueSet;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Real HTTP against the running server on a random port, bundled samples. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class TerminologyHttpTest {
    private static final FhirContext FHIR = FhirContext.forR4Cached();
    private static final String LOINC = "http://loinc.org";
    private static final String SNOMED = "http://snomed.info/sct";
    private static final String ICD = "http://fhir.de/CodeSystem/bfarm/icd-10-gm";
    private static final String BASE_URL = "https://github.com/yasssssssserrr/fhir-terminology-service/fhir";
    private static final String NORD_LIS = "http://hospital.example.org/fhir/CodeSystem/nord/lis";

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/fhir/" + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/fhir/" + path))
                .header("Content-Type", "application/fhir+json").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static String q(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static <T extends org.hl7.fhir.instance.model.api.IBaseResource> T parse(Class<T> type, HttpResponse<String> r) {
        return FHIR.newJsonParser().parseResource(type, r.body());
    }

    private static String param(Parameters p, String name) {
        return p.getParameter(name) == null ? null : p.getParameter(name).getValue().primitiveValue();
    }

    private static String expand(String id, String query) {
        return "ValueSet/" + id + "/$expand" + query;
    }

    // ---- CapabilityStatement

    @Test
    void capabilityStatementListsTheFourOperations() throws Exception {
        var response = get("metadata");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/fhir+json");
        CapabilityStatement cs = parse(CapabilityStatement.class, response);
        assertThat(cs.getFhirVersion().toCode()).startsWith("4.0");
        assertThat(cs.getDescription()).contains("$subsumes").contains("sample");
        var operations = cs.getRest().get(0).getResource().stream()
                .flatMap(r -> r.getOperation().stream().map(o -> r.getType() + "/" + o.getName())).toList();
        assertThat(operations).contains("ValueSet/expand", "ValueSet/validate-code", "CodeSystem/lookup", "ConceptMap/translate");
    }

    // ---- ValueSet/$expand

    @Test
    void expandsAnEnumeratedValueSetByUrlWithDisplaysFromTheCodeSystem() throws Exception {
        var response = get("ValueSet/$expand?url=" + q(BASE_URL + "/ValueSet/lab-diabetes"));
        assertThat(response.statusCode()).isEqualTo(200);
        ValueSet vs = parse(ValueSet.class, response);
        assertThat(vs.getExpansion().getTotal()).isEqualTo(5);
        assertThat(vs.getExpansion().getContains()).extracting(c -> c.getCode())
                .containsExactly("1558-6", "17856-6", "2339-0", "2345-7", "4548-4");
        var hba1c = vs.getExpansion().getContains().get(4);
        assertThat(hba1c.getSystem()).isEqualTo(LOINC);
        assertThat(hba1c.getDisplay()).isEqualTo("Hemoglobin A1c/Hemoglobin.total in Blood");
    }

    @Test
    void expandsByInstanceAndPagesWithCountAndOffset() throws Exception {
        ValueSet page = parse(ValueSet.class, get(expand("lab-renal-function", "?count=3&offset=2")));
        assertThat(page.getExpansion().getTotal()).isEqualTo(8);
        assertThat(page.getExpansion().getOffset()).isEqualTo(2);
        assertThat(page.getExpansion().getContains()).hasSize(3).extracting(c -> c.getCode())
                .containsExactly("3094-0", "33914-3", "38483-4");
    }

    @Test
    void filtersByTextInCodeOrDisplay() throws Exception {
        ValueSet vs = parse(ValueSet.class, get(expand("ckd-snomed", "?filter=STAGE%203")));
        assertThat(vs.getExpansion().getContains()).extracting(c -> c.getCode()).containsExactly("433144002");
        ValueSet byCode = parse(ValueSet.class, get(expand("ckd-icd10gm", "?filter=N18.8")));
        assertThat(byCode.getExpansion().getContains()).extracting(c -> c.getCode()).containsExactly("N18.80", "N18.89");
    }

    @Test
    void expandsAWholeCodeSystemIncludeAndSupportsPostWithParameters() throws Exception {
        String body = """
                {"resourceType":"Parameters","parameter":[
                  {"name":"url","valueUri":"%s/ValueSet/snomed-all"},{"name":"count","valueInteger":2}]}
                """.formatted(BASE_URL);
        ValueSet vs = parse(ValueSet.class, post("ValueSet/$expand", body));
        assertThat(vs.getExpansion().getTotal()).isEqualTo(23);
        assertThat(vs.getExpansion().getContains()).hasSize(2);
    }

    @Test
    void unknownValueSetIs404WithAnOperationOutcome() throws Exception {
        var response = get("ValueSet/$expand?url=" + q("http://example.org/nope"));
        assertThat(response.statusCode()).isEqualTo(404);
        OperationOutcome outcome = parse(OperationOutcome.class, response);
        assertThat(outcome.getIssueFirstRep().getDiagnostics()).contains("Unknown value set");
    }

    @Test
    void expandWithoutUrlOrIdIs400() throws Exception {
        assertThat(get("ValueSet/$expand").statusCode()).isEqualTo(400);
    }

    @Test
    void negativeCountIs400() throws Exception {
        assertThat(get(expand("lab-diabetes", "?count=-1")).statusCode()).isEqualTo(400);
    }

    // ---- ValueSet/$validate-code

    @Test
    void validatesAMemberCode() throws Exception {
        var response = get("ValueSet/$validate-code?url=" + q(BASE_URL + "/ValueSet/lab-diabetes")
                + "&system=" + q(LOINC) + "&code=4548-4");
        Parameters out = parse(Parameters.class, response);
        assertThat(param(out, "result")).isEqualTo("true");
        assertThat(param(out, "display")).isEqualTo("Hemoglobin A1c/Hemoglobin.total in Blood");
    }

    @Test
    void aCodeOfTheSystemButNotOfTheValueSetIsNotValid() throws Exception {
        Parameters out = parse(Parameters.class,
                get("ValueSet/lab-diabetes/$validate-code?system=" + q(LOINC) + "&code=2160-0"));
        assertThat(param(out, "result")).isEqualTo("false");
        assertThat(param(out, "message")).contains("2160-0").contains("not in the value set");
    }

    @Test
    void aWrongSystemIsNotValid() throws Exception {
        Parameters out = parse(Parameters.class,
                get("ValueSet/lab-diabetes/$validate-code?system=" + q(SNOMED) + "&code=4548-4"));
        assertThat(param(out, "result")).isEqualTo("false");
    }

    @Test
    void aWrongDisplayIsNotValidAndAnAnotherSpellingOfWhitespaceAndCaseIs() throws Exception {
        String path = "ValueSet/ckd-icd10gm/$validate-code?system=" + q(ICD) + "&code=N18.3&display=";
        Parameters wrong = parse(Parameters.class, get(path + q("Chronische Nierenkrankheit, Stadium 4")));
        assertThat(param(wrong, "result")).isEqualTo("false");
        assertThat(param(wrong, "message")).contains("Wrong display");
        assertThat(param(wrong, "display")).isEqualTo("Chronische Nierenkrankheit, Stadium 3");
        Parameters right = parse(Parameters.class, get(path + q("  chronische  NIERENKRANKHEIT, stadium 3 ")));
        assertThat(param(right, "result")).isEqualTo("true");
    }

    @Test
    void validatesACodingPostedAsParameters() throws Exception {
        String body = """
                {"resourceType":"Parameters","parameter":[
                  {"name":"url","valueUri":"%s/ValueSet/ckd-snomed"},
                  {"name":"coding","valueCoding":{"system":"%s","code":"709044004"}}]}
                """.formatted(BASE_URL, SNOMED);
        assertThat(param(parse(Parameters.class, post("ValueSet/$validate-code", body)), "result")).isEqualTo("true");
    }

    @Test
    void validateWithoutASystemIs400() throws Exception {
        assertThat(get("ValueSet/lab-diabetes/$validate-code?code=4548-4").statusCode()).isEqualTo(400);
    }

    // ---- CodeSystem/$lookup

    @Test
    void looksUpEachSampleCodeSystem() throws Exception {
        Parameters loinc = parse(Parameters.class, get("CodeSystem/$lookup?system=" + q(LOINC) + "&code=2339-0"));
        assertThat(param(loinc, "display")).isEqualTo("Glucose [Mass/volume] in Blood");
        assertThat(param(loinc, "version")).isEqualTo("sample");
        Parameters snomed = parse(Parameters.class, get("CodeSystem/$lookup?system=" + q(SNOMED) + "&code=709044004"));
        assertThat(param(snomed, "display")).isEqualTo("Chronic kidney disease");
        Parameters icd = parse(Parameters.class, get("CodeSystem/$lookup?system=" + q(ICD) + "&code=U07.1"));
        assertThat(param(icd, "display")).isEqualTo("COVID-19, Virus nachgewiesen");
        assertThat(param(icd, "name")).isEqualTo("ICD-10-GM");
    }

    @Test
    void lookupOfAnUnknownCodeOrSystemIs404() throws Exception {
        assertThat(get("CodeSystem/$lookup?system=" + q(LOINC) + "&code=0000-0").statusCode()).isEqualTo(404);
        assertThat(get("CodeSystem/$lookup?system=" + q("http://example.org/x") + "&code=1").statusCode()).isEqualTo(404);
    }

    @Test
    void readsCodeSystemMetadataWithoutConcepts() throws Exception {
        CodeSystem cs = parse(CodeSystem.class, get("CodeSystem/loinc"));
        assertThat(cs.getUrl()).isEqualTo(LOINC);
        assertThat(cs.getContent().toCode()).isEqualTo("not-present");
        assertThat(cs.getCount()).isEqualTo(29);
        assertThat(cs.getConcept()).isEmpty();
        assertThat(cs.getCopyright()).contains("LOINC");
    }

    // ---- ConceptMap/$translate

    @Test
    void translatesALocalLabCodeToLoincWithTheUnit() throws Exception {
        Parameters out = parse(Parameters.class,
                get("ConceptMap/$translate?system=" + q(NORD_LIS) + "&code=HBA1C&targetsystem=" + q(LOINC)));
        assertThat(param(out, "result")).isEqualTo("true");
        var match = out.getParameter("match").getPart();
        assertThat(match).extracting(p -> p.getName()).containsExactly("equivalence", "concept", "source", "comment");
        var concept = (org.hl7.fhir.r4.model.Coding) match.get(1).getValue();
        assertThat(concept.getSystem()).isEqualTo(LOINC);
        assertThat(concept.getCode()).isEqualTo("4548-4");
        assertThat(concept.getDisplay()).isEqualTo("Hemoglobin A1c/Hemoglobin.total in Blood");
    }

    @Test
    void theSameLocalCodeOfAnotherHospitalMapsIndependently() throws Exception {
        Parameters out = parse(Parameters.class, get("ConceptMap/$translate?system="
                + q("http://hospital.example.org/fhir/CodeSystem/sued/lis") + "&code=GLYCO"));
        var concept = (org.hl7.fhir.r4.model.Coding) out.getParameter("match").getPart().get(1).getValue();
        assertThat(concept.getCode()).isEqualTo("4548-4");
        Parameters none = parse(Parameters.class, get("ConceptMap/$translate?system="
                + q("http://hospital.example.org/fhir/CodeSystem/sued/lis") + "&code=HBA1C"));
        assertThat(param(none, "result")).isEqualTo("false");
    }

    @Test
    void aPendingMappingIsNotApplied() throws Exception {
        Parameters out = parse(Parameters.class, get("ConceptMap/$translate?system="
                + q("http://hospital.example.org/fhir/CodeSystem/sued/lis") + "&code=ACR-U"));
        assertThat(param(out, "result")).isEqualTo("false");
        assertThat(param(out, "message")).contains("No mapping found");
    }

    @Test
    void translatesIcd10gmToSnomedWithTheExampleMapByUrlAndByInstance() throws Exception {
        String url = BASE_URL + "/ConceptMap/icd10gm-to-snomed-example";
        Parameters byUrl = parse(Parameters.class,
                get("ConceptMap/$translate?url=" + q(url) + "&system=" + q(ICD) + "&code=N18.3"));
        var match = byUrl.getParameter("match").getPart();
        assertThat(match.get(0).getValue().primitiveValue()).isEqualTo("equivalent");
        var concept = (org.hl7.fhir.r4.model.Coding) match.get(1).getValue();
        assertThat(concept.getSystem()).isEqualTo(SNOMED);
        assertThat(concept.getCode()).isEqualTo("433144002");
        assertThat(concept.getDisplay()).isEqualTo("Chronic kidney disease stage 3");
        assertThat(match.get(2).getValue().primitiveValue()).isEqualTo(url);

        Parameters byId = parse(Parameters.class,
                get("ConceptMap/icd10gm-to-snomed-example/$translate?system=" + q(ICD) + "&code=E87.1"));
        assertThat(byId.getParameter("match").getPart().get(0).getValue().primitiveValue()).isEqualTo("narrower");
    }

    @Test
    void aCodeWithoutAMappingAndAWrongTargetSystemGiveResultFalse() throws Exception {
        assertThat(param(parse(Parameters.class, get("ConceptMap/$translate?system=" + q(ICD) + "&code=N18.80")), "result"))
                .isEqualTo("false");
        assertThat(param(parse(Parameters.class,
                get("ConceptMap/$translate?system=" + q(ICD) + "&code=N18.3&targetsystem=" + q(LOINC))), "result"))
                .isEqualTo("false");
    }

    @Test
    void translateOfAnUnknownMapIs404() throws Exception {
        assertThat(get("ConceptMap/$translate?url=" + q("http://example.org/x") + "&system=a&code=b").statusCode()).isEqualTo(404);
    }

    // ---- CodeSystem/$validate-code

    @Test
    void codeSystemValidateCodeByTypeAndInstance() throws Exception {
        Parameters ok = parse(Parameters.class, get("CodeSystem/$validate-code?url=" + q(LOINC) + "&code=2339-0"));
        assertThat(param(ok, "result")).isEqualTo("true");
        assertThat(param(ok, "display")).isEqualTo("Glucose [Mass/volume] in Blood");
        Parameters bySystem = parse(Parameters.class, get("CodeSystem/$validate-code?system=" + q(ICD)
                + "&code=N18.3&display=" + q(" chronische nierenkrankheit,  STADIUM 3")));
        assertThat(param(bySystem, "result")).isEqualTo("true");
        Parameters byId = parse(Parameters.class, get("CodeSystem/snomed-ct/$validate-code?code=709044004"));
        assertThat(param(byId, "result")).isEqualTo("true");
    }

    @Test
    void codeSystemValidateCodeReportsWrongDisplayAndUnknownCode() throws Exception {
        Parameters wrong = parse(Parameters.class, get("CodeSystem/$validate-code?url=" + q(LOINC) + "&code=2339-0&display=Nope"));
        assertThat(param(wrong, "result")).isEqualTo("false");
        assertThat(param(wrong, "message")).contains("Wrong display");
        assertThat(param(wrong, "display")).isEqualTo("Glucose [Mass/volume] in Blood");
        Parameters unknown = parse(Parameters.class, get("CodeSystem/$validate-code?url=" + q(LOINC) + "&code=0000-0"));
        assertThat(param(unknown, "result")).isEqualTo("false");
        assertThat(param(unknown, "message")).contains("0000-0").contains("not in the code system");
    }

    @Test
    void codeSystemValidateCodeErrors() throws Exception {
        assertThat(get("CodeSystem/$validate-code?url=" + q("http://example.org/x") + "&code=1").statusCode()).isEqualTo(404);
        assertThat(get("CodeSystem/$validate-code?url=" + q(LOINC)).statusCode()).isEqualTo(400);
        assertThat(get("CodeSystem/$validate-code?code=2339-0").statusCode()).isEqualTo(400);
        assertThat(get("CodeSystem/nope/$validate-code?code=1").statusCode()).isEqualTo(404);
    }

    @Test
    void codeSystemValidateCodeWithPostedCoding() throws Exception {
        String body = """
                {"resourceType":"Parameters","parameter":[
                  {"name":"url","valueUri":"%s"},
                  {"name":"coding","valueCoding":{"system":"%s","code":"U07.1","display":"COVID-19, Virus nachgewiesen"}}]}
                """.formatted(ICD, ICD);
        assertThat(param(parse(Parameters.class, post("CodeSystem/$validate-code", body)), "result")).isEqualTo("true");
        String codeOnly = """
                {"resourceType":"Parameters","parameter":[
                  {"name":"url","valueUri":"%s"},{"name":"code","valueString":"U07.1"},{"name":"display","valueString":"x"}]}
                """.formatted(ICD);
        assertThat(param(parse(Parameters.class, post("CodeSystem/$validate-code", codeOnly)), "result")).isEqualTo("false");
    }

    // ---- reverse $translate

    private static List<org.hl7.fhir.r4.model.Coding> concepts(Parameters p) {
        return p.getParameter().stream().filter(x -> x.getName().equals("match"))
                .map(x -> (org.hl7.fhir.r4.model.Coding) x.getPart().stream().filter(y -> y.getName().equals("concept")).findFirst().orElseThrow().getValue())
                .toList();
    }

    @Test
    void reverseTranslateReturnsTheLocalCodeOfEveryHospitalWithItsUnit() throws Exception {
        Parameters out = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(LOINC) + "&code=4548-4&reverse=true"));
        assertThat(param(out, "result")).isEqualTo("true");
        assertThat(concepts(out)).extracting(c -> c.getSystem() + "#" + c.getCode()).containsExactlyInAnyOrder(
                "http://hospital.example.org/fhir/CodeSystem/nord/lis#HBA1C",
                "http://hospital.example.org/fhir/CodeSystem/sued/lis#GLYCO");
        var comments = out.getParameter().stream().filter(p -> p.getName().equals("match"))
                .flatMap(p -> p.getPart().stream()).filter(p -> p.getName().equals("comment"))
                .map(p -> p.getValue().primitiveValue()).toList();
        assertThat(comments).containsOnly("UCUM unit: %");
        assertThat(concepts(out)).extracting(c -> c.getDisplay()).containsExactlyInAnyOrder("HbA1c", "Glykohämoglobin A1c");
    }

    @Test
    void reverseTranslateDoesNotReturnPendingMappingsAndCanBeRestrictedToATargetSystem() throws Exception {
        Parameters acr = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(LOINC) + "&code=14959-1&reverse=true"));
        assertThat(concepts(acr)).extracting(c -> c.getCode()).containsExactly("UACR"); // sued ACR-U is pending
        Parameters sued = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(LOINC)
                + "&code=4548-4&reverse=true&targetsystem=" + q("http://hospital.example.org/fhir/CodeSystem/sued/lis")));
        assertThat(concepts(sued)).extracting(c -> c.getCode()).containsExactly("GLYCO");
        Parameters none = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(LOINC) + "&code=0000-0&reverse=true"));
        assertThat(param(none, "result")).isEqualTo("false");
        assertThat(param(none, "message")).contains("(reverse)");
    }

    @Test
    void reverseTranslateTurnsTheEquivalenceAround() throws Exception {
        Parameters eq = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(SNOMED) + "&code=433144002&reverse=true"));
        assertThat(concepts(eq).get(0).getCode()).isEqualTo("N18.3");
        assertThat(concepts(eq).get(0).getDisplay()).isEqualTo("Chronische Nierenkrankheit, Stadium 3");
        assertThat(eq.getParameter("match").getPart().get(0).getValue().primitiveValue()).isEqualTo("equivalent");
        // E87.1 -> 89627008 is "narrower", so the way back is "wider"; E78.0 -> 13644009 is "wider", back is "narrower"
        Parameters back = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(SNOMED) + "&code=89627008&reverse=true"));
        assertThat(back.getParameter("match").getPart().get(0).getValue().primitiveValue()).isEqualTo("wider");
        Parameters back2 = parse(Parameters.class, get("ConceptMap/$translate?system=" + q(SNOMED) + "&code=13644009&reverse=true"));
        assertThat(back2.getParameter("match").getPart().get(0).getValue().primitiveValue()).isEqualTo("narrower");
    }

    @Test
    void reverseTranslateByInstanceAndPost() throws Exception {
        String body = """
                {"resourceType":"Parameters","parameter":[
                  {"name":"system","valueUri":"%s"},{"name":"code","valueCode":"709044004"},{"name":"reverse","valueBoolean":true}]}
                """.formatted(SNOMED);
        Parameters out = parse(Parameters.class, post("ConceptMap/icd10gm-to-snomed-example/$translate", body));
        assertThat(concepts(out)).extracting(c -> c.getCode()).containsExactly("N18.9");
    }

    // ---- ValueSet filters over HTTP

    @Test
    void expandsARegexFilteredAndAnExcludingValueSet() throws Exception {
        ValueSet regex = parse(ValueSet.class, get(expand("ckd-icd10gm-regex", "")));
        ValueSet enumerated = parse(ValueSet.class, get(expand("ckd-icd10gm", "")));
        assertThat(regex.getExpansion().getContains()).extracting(c -> c.getCode())
                .containsExactlyElementsOf(enumerated.getExpansion().getContains().stream().map(c -> c.getCode()).toList());
        ValueSet staged = parse(ValueSet.class, get(expand("ckd-icd10gm-staged", "")));
        assertThat(staged.getExpansion().getContains()).extracting(c -> c.getCode())
                .containsExactly("N18.1", "N18.2", "N18.3", "N18.4", "N18.5");
        Parameters in = parse(Parameters.class, get("ValueSet/ckd-icd10gm-staged/$validate-code?system=" + q(ICD) + "&code=N18.3"));
        Parameters out = parse(Parameters.class, get("ValueSet/ckd-icd10gm-staged/$validate-code?system=" + q(ICD) + "&code=N18.9"));
        assertThat(param(in, "result")).isEqualTo("true");
        assertThat(param(out, "result")).isEqualTo("false");
    }

    @Test
    void theAdminReloadEndpointDoesNotExistByDefault() throws Exception {
        var response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/admin/reload"))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(404);
    }

    // ---- search

    @Test
    void searchesResourcesByUrl() throws Exception {
        var bundle = FHIR.newJsonParser().parseResource(org.hl7.fhir.r4.model.Bundle.class,
                get("ValueSet?url=" + q(BASE_URL + "/ValueSet/ckd-snomed")).body());
        assertThat(bundle.getEntry()).hasSize(1);
        assertThat(List.of(get("ConceptMap").statusCode(), get("CodeSystem").statusCode())).containsOnly(200);
    }
}
