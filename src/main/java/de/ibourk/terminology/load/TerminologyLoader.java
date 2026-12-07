package de.ibourk.terminology.load;

import ca.uhn.fhir.context.FhirContext;
import de.ibourk.terminology.TerminologyStore;
import de.ibourk.terminology.TerminologyStore.CodeSystemData;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.ValueSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Builds the store. Per code system, a licensed release in the configured folder replaces the bundled sample. Value sets
 * and concept maps come from the classpath and from the same folder.
 */
public final class TerminologyLoader {
    private static final Logger LOG = LoggerFactory.getLogger(TerminologyLoader.class);

    public static final String LOINC = "http://loinc.org";
    public static final String SNOMED = "http://snomed.info/sct";
    public static final String ICD10GM = "http://fhir.de/CodeSystem/bfarm/icd-10-gm";

    private static final FhirContext FHIR = FhirContext.forR4Cached();

    private TerminologyLoader() {}

    private enum Kind { LOINC, SNOMED, ICD10GM }

    private record Spec(Kind kind, String id, String url, String name, String title, String copyright, String folder,
                        String filePattern, String sample) {}

    private static final List<Spec> SPECS = List.of(
            new Spec(Kind.LOINC, "loinc", LOINC, "LOINC", "LOINC",
                    "This material contains content from LOINC (http://loinc.org). LOINC is copyright Regenstrief "
                            + "Institute, Inc. and the Logical Observation Identifiers Names and Codes (LOINC) Committee "
                            + "and is available at no cost under the license at http://loinc.org/license.",
                    "loinc", "Loinc.csv", "loinc.csv"),
            new Spec(Kind.SNOMED, "snomed-ct", SNOMED, "SNOMED_CT", "SNOMED CT",
                    "This material includes SNOMED Clinical Terms (SNOMED CT), which is used by permission of SNOMED "
                            + "International. SNOMED CT is a registered trademark of SNOMED International. Use in Germany "
                            + "requires an affiliate licence from the National Release Center at BfArM.",
                    "snomed", "sct2_Description_Snapshot*.txt", null), // no bundled sample: licensed release only
            new Spec(Kind.ICD10GM, "icd-10-gm", ICD10GM, "ICD_10_GM", "ICD-10-GM",
                    "ICD-10-GM, Bundesinstitut fuer Arzneimittel und Medizinprodukte (BfArM). Use is subject to the "
                            + "BfArM terms of use.",
                    "icd10gm", "*.xml", "icd10gm.csv"));

    /** @param releaseDir folder with licensed releases, or null to serve the samples only */
    public static TerminologyStore load(Path releaseDir) throws IOException {
        List<CodeSystemData> codeSystems = new ArrayList<>();
        for (Spec spec : SPECS) {
            CodeSystemData cs = loadCodeSystem(spec, releaseDir);
            if (cs != null) codeSystems.add(cs);
        }

        List<ValueSet> valueSets = new ArrayList<>();
        for (Resource r : classpath("classpath:terminology/valuesets/*.json")) {
            valueSets.add(parse(ValueSet.class, r.getInputStream()));
        }
        List<ConceptMap> conceptMaps = new ArrayList<>();
        for (Resource r : classpath("classpath:terminology/conceptmaps/*.json")) {
            conceptMaps.add(parse(ConceptMap.class, r.getInputStream()));
        }
        if (releaseDir != null) {
            valueSets.addAll(parseFolder(ValueSet.class, releaseDir.resolve("valuesets")));
            conceptMaps.addAll(parseFolder(ConceptMap.class, releaseDir.resolve("conceptmaps")));
        }
        Path localCsv = releaseDir == null ? null : releaseDir.resolve("local-to-loinc.csv");
        try (Reader in = localCsv != null && Files.isRegularFile(localCsv)
                ? Files.newBufferedReader(localCsv, StandardCharsets.UTF_8)
                : reader(new org.springframework.core.io.ClassPathResource("terminology/local-to-loinc.csv").getInputStream())) {
            conceptMaps.add(LocalLabMap.read(in));
        }

        warnAboutUnknownCodes(codeSystems, valueSets);
        return new TerminologyStore(List.copyOf(codeSystems), List.copyOf(valueSets), List.copyOf(conceptMaps));
    }

    private static CodeSystemData loadCodeSystem(Spec spec, Path releaseDir) throws IOException {
        Path file = releaseDir == null ? null : findFile(releaseDir.resolve(spec.folder()), spec.filePattern());
        Map<String, String> concepts;
        String version;
        String description;
        if (file != null) {
            concepts = readRelease(spec.kind(), file);
            version = "user-supplied";
            description = "User-supplied release loaded from " + file.getFileName() + ": " + concepts.size()
                    + " concepts, no hierarchy and no properties.";
            LOG.info("{}: loaded {} concepts from {}", spec.title(), concepts.size(), file);
        } else if (spec.sample() == null) {
            LOG.info("{}: no release supplied and no bundled sample, not served", spec.title());
            return null;
        } else {
            try (Reader in = reader(new org.springframework.core.io.ClassPathResource(
                    "terminology/sample/" + spec.sample()).getInputStream())) {
                concepts = spec.kind() == Kind.LOINC ? ReleaseReaders.loinc(in) : ReleaseReaders.sample(in);
            }
            version = "sample";
            description = "Hand-checked sample of " + concepts.size() + " concepts, not the complete code system.";
            LOG.info("{}: serving the {}-concept sample", spec.title(), concepts.size());
        }
        return new CodeSystemData(spec.id(), spec.url(), spec.name(), spec.title(), version, description,
                spec.copyright(), concepts);
    }

    private static Map<String, String> readRelease(Kind kind, Path file) throws IOException {
        if (kind == Kind.ICD10GM) {
            try (InputStream in = Files.newInputStream(file)) {
                return ReleaseReaders.icd10gm(in);
            }
        }
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return kind == Kind.LOINC ? ReleaseReaders.loinc(in) : ReleaseReaders.snomed(in);
        }
    }

    private static Path findFile(Path folder, String glob) throws IOException {
        if (!Files.isDirectory(folder)) return null;
        PathMatcher matcher = folder.getFileSystem().getPathMatcher("glob:" + glob);
        try (Stream<Path> files = Files.list(folder)) {
            // the newest release by file name
            return files.filter(p -> matcher.matches(p.getFileName())).max(Comparator.naturalOrder()).orElse(null);
        }
    }

    private static Resource[] classpath(String pattern) throws IOException {
        try {
            return new PathMatchingResourcePatternResolver().getResources(pattern);
        } catch (java.io.FileNotFoundException e) {
            return new Resource[0]; // a folder with no bundled resources, e.g. conceptmaps/ now that no example map ships
        }
    }

    private static <T extends org.hl7.fhir.instance.model.api.IBaseResource> List<T> parseFolder(Class<T> type, Path folder)
            throws IOException {
        List<T> resources = new ArrayList<>();
        if (!Files.isDirectory(folder)) return resources;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                try (InputStream in = Files.newInputStream(p)) {
                    resources.add(parse(type, in));
                }
            }
        }
        return resources;
    }

    private static <T extends org.hl7.fhir.instance.model.api.IBaseResource> T parse(Class<T> type, InputStream in)
            throws IOException {
        try (in) {
            return FHIR.newJsonParser().parseResource(type, new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    private static Reader reader(InputStream in) {
        return new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    private static void warnAboutUnknownCodes(List<CodeSystemData> codeSystems, List<ValueSet> valueSets) {
        for (ValueSet vs : valueSets) {
            List<String> missing = new ArrayList<>();
            for (var include : vs.getCompose().getInclude()) {
                var cs = codeSystems.stream().filter(c -> c.url().equals(include.getSystem())).findFirst();
                for (var concept : include.getConcept()) {
                    if (cs.isEmpty() || !cs.get().concepts().containsKey(concept.getCode())) missing.add(concept.getCode());
                }
            }
            if (!missing.isEmpty()) {
                LOG.warn("ValueSet {} lists {} codes that are not in the loaded code systems; they are left out of expansions: {}",
                        vs.getUrl(), missing.size(), missing);
            }
        }
    }
}
