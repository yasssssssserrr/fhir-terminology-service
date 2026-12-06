package de.ibourk.terminology.fhir;

import ca.uhn.fhir.rest.annotation.IdParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.annotation.OptionalParam;
import ca.uhn.fhir.rest.annotation.Read;
import ca.uhn.fhir.rest.annotation.Search;
import ca.uhn.fhir.rest.param.UriParam;
import ca.uhn.fhir.rest.server.IResourceProvider;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import de.ibourk.terminology.TerminologyStore;
import java.util.List;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;

class ConceptMapProvider implements IResourceProvider {
    private final TerminologyStore store;
    private final TerminologyOperations operations;

    ConceptMapProvider(TerminologyStore store, TerminologyOperations operations) {
        this.store = store;
        this.operations = operations;
    }

    @Override
    public Class<ConceptMap> getResourceType() {
        return ConceptMap.class;
    }

    @Read
    public ConceptMap read(@IdParam IdType id) {
        return store.conceptMapById(id.getIdPart()).map(ConceptMap::copy)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @Search
    public List<ConceptMap> search(@OptionalParam(name = "url") UriParam url) {
        return store.conceptMaps().stream()
                .filter(c -> url == null || url.getValue().equals(c.getUrl())).map(ConceptMap::copy).toList();
    }

    /** Without a url, every concept map whose group has this source system is tried. */
    @Operation(name = "$translate", idempotent = true)
    public Parameters translate(@OperationParam(name = "url") UriType url, @OperationParam(name = "code") StringType code,
                                @OperationParam(name = "system") UriType system,
                                @OperationParam(name = "targetsystem") UriType targetSystem,
                                @OperationParam(name = "coding") Coding coding) {
        List<ConceptMap> maps = url == null ? store.conceptMaps() : List.of(store.conceptMap(url.getValue())
                .orElseThrow(() -> new ResourceNotFoundException("Unknown concept map " + url.getValue())));
        return translate(maps, code, system, targetSystem, coding);
    }

    @Operation(name = "$translate", idempotent = true)
    public Parameters translateInstance(@IdParam IdType id, @OperationParam(name = "code") StringType code,
                                        @OperationParam(name = "system") UriType system,
                                        @OperationParam(name = "targetsystem") UriType targetSystem,
                                        @OperationParam(name = "coding") Coding coding) {
        return translate(List.of(read(id)), code, system, targetSystem, coding);
    }

    private Parameters translate(List<ConceptMap> maps, StringType code, UriType system, UriType targetSystem, Coding coding) {
        String target = targetSystem == null ? null : targetSystem.getValue();
        if (coding != null) return operations.translate(maps, coding.getSystem(), coding.getCode(), target);
        return operations.translate(maps, system == null ? null : system.getValue(), ValueSetProvider.text(code), target);
    }
}
