package de.ibourk.terminology.fhir;

import static org.assertj.core.api.Assertions.assertThat;

import ca.uhn.fhir.context.FhirContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.hl7.fhir.r4.model.CapabilityStatement;
import org.hl7.fhir.r4.model.Parameters;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** The same server started on a release folder: its concepts replace the samples. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "terminology.release-dir=src/test/resources/release")
class ReleaseFolderHttpTest {
    @LocalServerPort
    int port;

    private String get(String path) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/fhir/" + path)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }

    @Test
    void servesTheConceptsOfTheSuppliedRelease() throws Exception {
        Parameters out = FhirContext.forR4Cached().newJsonParser().parseResource(Parameters.class,
                get("CodeSystem/$lookup?system=http%3A%2F%2Floinc.org&code=99990-1"));
        assertThat(out.getParameter("display").getValue().primitiveValue())
                .isEqualTo("Fixture concept, with a comma and \"quotes\"");
        assertThat(out.getParameter("version").getValue().primitiveValue()).isEqualTo("user-supplied");
    }

    @Test
    void theSampleConceptsAreGoneAndTheCapabilityStatementSaysSo() throws Exception {
        assertThat(get("CodeSystem/$lookup?system=http%3A%2F%2Floinc.org&code=2339-0")).contains("OperationOutcome");
        CapabilityStatement cs = FhirContext.forR4Cached().newJsonParser()
                .parseResource(CapabilityStatement.class, get("metadata"));
        assertThat(cs.getDescription()).contains("LOINC user-supplied (2 concepts)");
    }

    @Test
    void reverseTranslateTurnsNarrowerIntoWider() throws Exception {
        Parameters out = FhirContext.forR4Cached().newJsonParser().parseResource(Parameters.class,
                get("ConceptMap/$translate?system=http%3A%2F%2Fsnomed.info%2Fsct&code=99999001&reverse=true"));
        var match = out.getParameter("match").getPart();
        assertThat(match.get(0).getValue().primitiveValue()).isEqualTo("wider");
        assertThat(((org.hl7.fhir.r4.model.Coding) match.get(1).getValue()).getCode()).isEqualTo("E11");
    }

    @Test
    void valueSetsThatNameMissingCodesExpandToWhatExists() throws Exception {
        var vs = FhirContext.forR4Cached().newJsonParser().parseResource(org.hl7.fhir.r4.model.ValueSet.class,
                get("ValueSet/lab-diabetes/$expand"));
        assertThat(vs.getExpansion().getTotal()).isZero();
    }
}
