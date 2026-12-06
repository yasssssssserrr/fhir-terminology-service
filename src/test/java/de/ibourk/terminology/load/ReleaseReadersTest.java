package de.ibourk.terminology.load;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ReleaseReadersTest {
    private static final Path RELEASE = Path.of("src/test/resources/release");

    @Test
    void readsQuotedCommasQuotesAndLineBreaksInLoincCsv() throws IOException {
        try (var in = Files.newBufferedReader(RELEASE.resolve("loinc/Loinc.csv"), StandardCharsets.UTF_8)) {
            assertThat(ReleaseReaders.loinc(in)).containsExactly(
                    org.assertj.core.api.Assertions.entry("99990-1", "Fixture concept, with a comma and \"quotes\""),
                    org.assertj.core.api.Assertions.entry("99991-9", "Fixture concept\nwith a line break"));
        }
    }

    @Test
    void readsOnlyActiveEnglishFullySpecifiedNamesWithoutSemanticTag() throws IOException {
        try (var in = Files.newBufferedReader(RELEASE.resolve("snomed/sct2_Description_Snapshot-en_FIXTURE.txt"))) {
            assertThat(ReleaseReaders.snomed(in)).containsOnly(
                    org.assertj.core.api.Assertions.entry("73211009", "Diabetes mellitus"),
                    org.assertj.core.api.Assertions.entry("22222222", "Fixture finding (with (nested) tag)"));
        }
    }

    @Test
    void readsPreferredLabelsOfCategoriesFromClamlWithADoctype() throws IOException {
        try (var in = Files.newInputStream(RELEASE.resolve("icd10gm/icd10gm-fixture-claml.xml"))) {
            assertThat(ReleaseReaders.icd10gm(in)).containsOnly(
                    org.assertj.core.api.Assertions.entry("E11", "Fixture Kategorie"),
                    org.assertj.core.api.Assertions.entry("E11.9", "Fixture Kode mit Verweis und Zeilenumbruch"));
        }
    }

    @Test
    void refusesAClamlFileThatIsNotXml() {
        var in = new java.io.ByteArrayInputStream("code;title".getBytes(StandardCharsets.UTF_8));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ReleaseReaders.icd10gm(in))
                .isInstanceOf(IOException.class);
    }

    @Test
    void refusesACsvThatEndsInsideAQuote() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> ReleaseReaders.sample(new StringReader("code,display\nA,\"open")))
                .isInstanceOf(IOException.class);
    }

    @Test
    void localLabMapKeepsOnlyApprovedRowsPerHospitalAndSource() throws IOException {
        var csv = """
                hospital,source,local_code,local_display,loinc,ucum,status,version
                nord,LIS,HBA1C,HbA1c,4548-4,%,APPROVED,1
                sued,LIS,ACR-U,Albumin/Creatinin im Urin,14959-1,mg/g,PENDING,1
                sued,POCT,STIX-PH,Harnstix pH,5803-2,[pH],APPROVED,1
                """;
        var map = LocalLabMap.read(new StringReader(csv));
        assertThat(map.getGroup()).extracting(g -> g.getSource()).containsExactly(
                "http://hospital.example.org/fhir/CodeSystem/nord/lis",
                "http://hospital.example.org/fhir/CodeSystem/sued/poct");
        assertThat(map.getGroupFirstRep().getElementFirstRep().getTargetFirstRep().getComment()).isEqualTo("UCUM unit: %");
    }
}
