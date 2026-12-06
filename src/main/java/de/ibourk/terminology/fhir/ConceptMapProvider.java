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
import de.ibourk.terminology.TerminologyRegistry;
import java.util.List;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.ConceptMap;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;

class ConceptMapProvider implements IResourceProvider {
    private final TerminologyRegistry registry;
    private final TerminologyOperations operations;

    ConceptMapProvider(TerminologyRegistry registry, TerminologyOperations operations) {
        this.registry = registry;
        this.operations = operations;
    }

    @Override
    public Class<ConceptMap> getResourceType() {
        return ConceptMap.class;
    }

    @Read
    public ConceptMap read(@IdParam IdType id) {
        return registry.store().conceptMapById(id.getIdPart()).map(ConceptMap::copy)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @Search
    public List<ConceptMap> search(@OptionalParam(name = "url") UriParam url) {
        return registry.store().conceptMaps().stream()
                .filter(c -> url == null || url.getValue().equals(c.getUrl())).map(ConceptMap::copy).toList();
    }

    /** Without a url, every concept map whose group has this source system is tried. */
    @Operation(name = "$translate", idempotent = true)
    public Parameters translate(@OperationParam(name = "url") UriType url, @OperationParam(name = "code") StringType code,
                                @OperationParam(name = "system") UriType system,
                                @OperationParam(name = "targetsystem") UriType targetSystem,
                                @OperationParam(name = "coding") Coding coding,
                                @OperationParam(name = "reverse") BooleanType reverse) {
        List<ConceptMap> maps = url == null ? registry.store().conceptMaps() : List.of(registry.store().conceptMap(url.getValue())
                .orElseThrow(() -> new ResourceNotFoundException("Unknown concept map " + url.getValue())));
        return translate(maps, code, system, targetSystem, coding, reverse);
    }

    @Operation(name = "$translate", idempotent = true)
    public Parameters translateInstance(@IdParam IdType id, @OperationParam(name = "code") StringType code,
                                        @OperationParam(name = "system") UriType system,
                                        @OperationParam(name = "targetsystem") UriType targetSystem,
                                        @OperationParam(name = "coding") Coding coding,
                                        @OperationParam(name = "reverse") BooleanType reverse) {
        return translate(List.of(read(id)), code, system, targetSystem, coding, reverse);
    }

    private Parameters translate(List<ConceptMap> maps, StringType code, UriType system, UriType targetSystem, Coding coding,
                              BooleanType reverse) {
        String target = targetSystem == null ? null : targetSystem.getValue();
        boolean back = reverse != null && Boolean.TRUE.equals(reverse.getValue());
        if (coding != null) return operations.translate(maps, coding.getSystem(), coding.getCode(), target, back);
        return operations.translate(maps, system == null ? null : system.getValue(), ValueSetProvider.text(code), target, back);
    }
}
