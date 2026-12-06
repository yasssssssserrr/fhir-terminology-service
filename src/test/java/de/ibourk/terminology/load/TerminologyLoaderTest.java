package de.ibourk.terminology.load;

import static org.assertj.core.api.Assertions.assertThat;

import de.ibourk.terminology.TerminologyStore;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class TerminologyLoaderTest {

    @Test
    void samplesAreTheDefault() throws IOException {
        TerminologyStore store = TerminologyLoader.load(null);
        assertThat(store.codeSystems()).extracting(c -> c.version()).containsOnly("sample");
        assertThat(store.codeSystem(TerminologyLoader.LOINC).orElseThrow().concepts()).hasSize(29);
        assertThat(store.codeSystem(TerminologyLoader.SNOMED).orElseThrow().concepts()).hasSize(23);
        assertThat(store.codeSystem(TerminologyLoader.ICD10GM).orElseThrow().concepts()).hasSize(21);
    }

    @Test
    void everyCodeOfEveryValueSetAndConceptMapIsInTheSampleCodeSystems() throws IOException {
        TerminologyStore store = TerminologyLoader.load(null);
        for (var vs : store.valueSets()) {
            for (var include : vs.getCompose().getInclude()) {
                var cs = store.codeSystem(include.getSystem()).orElseThrow();
                include.getConcept().forEach(c -> assertThat(cs.concepts()).as(vs.getId() + " " + c.getCode()).containsKey(c.getCode()));
            }
        }
        for (var map : store.conceptMaps()) {
            for (var group : map.getGroup()) {
                var target = store.codeSystem(group.getTarget()).orElseThrow();
                for (var element : group.getElement()) {
                    // local codes are not in a code system of this service; every target is
                    if (store.codeSystem(group.getSource()).isPresent()) {
                        assertThat(store.codeSystem(group.getSource()).get().concepts())
                                .as(map.getId() + " source " + element.getCode()).containsKey(element.getCode());
                    }
                    element.getTarget().forEach(t -> assertThat(target.concepts())
                            .as(map.getId() + " target " + t.getCode()).containsKey(t.getCode()));
                }
            }
        }
    }

    @Test
    void aReleaseFolderReplacesTheSampleOfEachSystemItHasAFileFor() throws IOException {
        TerminologyStore store = TerminologyLoader.load(Path.of("src/test/resources/release"));
        assertThat(store.codeSystem(TerminologyLoader.LOINC).orElseThrow().concepts()).hasSize(2);
        assertThat(store.codeSystem(TerminologyLoader.SNOMED).orElseThrow().concepts()).hasSize(2);
        assertThat(store.codeSystem(TerminologyLoader.ICD10GM).orElseThrow().concepts()).hasSize(2);
        assertThat(store.codeSystems()).extracting(c -> c.version()).containsOnly("user-supplied");
    }
}
