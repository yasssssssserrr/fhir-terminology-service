package de.ibourk.terminology.load;

import java.io.IOException;
import java.io.Reader;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.ConceptMap.ConceptMapGroupComponent;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;

/**
 * Turns the reviewed mapping table of the HL7 v2 to FHIR to OMOP pipeline (hospital, source, local_code, local_display,
 * loinc, ucum, status, version) into one ConceptMap with a group per hospital and source system. Only APPROVED rows are
 * mapped, as in the pipeline.
 */
public final class LocalLabMap {
    public static final String URL = "https://github.com/yasssssssserrr/fhir-terminology-service/fhir/ConceptMap/local-lab-to-loinc";
    public static final String LOINC = "http://loinc.org";
    private static final String LOCAL_SYSTEM_BASE = "http://hospital.example.org/fhir/CodeSystem/";

    private LocalLabMap() {}

    public static String localSystem(String hospital, String source) {
        return LOCAL_SYSTEM_BASE + hospital + "/" + source.toLowerCase(Locale.ROOT);
    }

    public static ConceptMap read(Reader in) throws IOException {
        ConceptMap map = new ConceptMap();
        map.setId("local-lab-to-loinc");
        map.setUrl(URL);
        map.setName("LocalLabToLoinc");
        map.setTitle("Local laboratory codes to LOINC (example hospitals)");
        map.setStatus(PublicationStatus.DRAFT);
        map.setExperimental(true);
        map.setDescription("Local laboratory test codes of two synthetic hospitals to LOINC, from the reviewed mapping "
                + "table of the hl7v2-fhir-omop-pipeline repository. Only approved mappings are included. Example data, "
                + "not a mapping for real laboratories.");
        map.setTarget(new org.hl7.fhir.r4.model.UriType(LOINC));
        Map<String, ConceptMapGroupComponent> groups = new LinkedHashMap<>();
        Csv.read(in, ',', row -> {
            if (!"APPROVED".equals(row.get("status"))) return;
            String system = localSystem(row.get("hospital"), row.get("source"));
            ConceptMapGroupComponent group = groups.computeIfAbsent(system, s -> {
                ConceptMapGroupComponent g = map.addGroup();
                g.setSource(s).setTarget(LOINC);
                return g;
            });
            var element = group.addElement().setCode(row.get("local_code")).setDisplay(row.get("local_display"));
            element.addTarget().setCode(row.get("loinc"))
                    .setEquivalence(org.hl7.fhir.r4.model.Enumerations.ConceptMapEquivalence.EQUIVALENT)
                    .setComment("UCUM unit: " + row.get("ucum"));
        });
        return map;
    }
}
