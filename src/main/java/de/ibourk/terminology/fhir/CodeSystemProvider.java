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
import de.ibourk.terminology.TerminologyStore.CodeSystemData;
import java.util.List;
import org.hl7.fhir.r4.model.CodeSystem;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;

class CodeSystemProvider implements IResourceProvider {
    private final TerminologyRegistry registry;
    private final TerminologyOperations operations;

    CodeSystemProvider(TerminologyRegistry registry, TerminologyOperations operations) {
        this.registry = registry;
        this.operations = operations;
    }

    @Override
    public Class<CodeSystem> getResourceType() {
        return CodeSystem.class;
    }

    @Read
    public CodeSystem read(@IdParam IdType id) {
        return registry.store().codeSystemById(id.getIdPart()).map(CodeSystemProvider::resource)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @Search
    public List<CodeSystem> search(@OptionalParam(name = "url") UriParam url) {
        return registry.store().codeSystems().stream().filter(c -> url == null || url.getValue().equals(c.url()))
                .map(CodeSystemProvider::resource).toList();
    }

    @Operation(name = "$lookup", idempotent = true)
    public Parameters lookup(@OperationParam(name = "code") StringType code, @OperationParam(name = "system") UriType system,
                             @OperationParam(name = "coding") Coding coding) {
        if (coding != null) return operations.lookup(coding.getSystem(), coding.getCode());
        return operations.lookup(system == null ? null : system.getValue(), ValueSetProvider.text(code));
    }

    /** R4 names the code system url `url`; `system` is accepted too, as in $lookup. */
    @Operation(name = "$validate-code", idempotent = true)
    public Parameters validateCode(@OperationParam(name = "url") UriType url, @OperationParam(name = "system") UriType system,
                                   @OperationParam(name = "code") StringType code,
                                   @OperationParam(name = "display") StringType display,
                                   @OperationParam(name = "coding") Coding coding) {
        String systemUrl = url != null ? url.getValue() : system == null ? null : system.getValue();
        return validate(systemUrl, code, display, coding);
    }

    @Operation(name = "$validate-code", idempotent = true)
    public Parameters validateCodeInstance(@IdParam IdType id, @OperationParam(name = "code") StringType code,
                                           @OperationParam(name = "display") StringType display,
                                           @OperationParam(name = "coding") Coding coding) {
        return validate(read(id).getUrl(), code, display, coding);
    }

    private Parameters validate(String systemUrl, StringType code, StringType display, Coding coding) {
        if (coding != null) {
            return operations.validateCodeInSystem(systemUrl != null ? systemUrl : coding.getSystem(), coding.getCode(),
                    coding.hasDisplay() ? coding.getDisplay() : ValueSetProvider.text(display));
        }
        return operations.validateCodeInSystem(systemUrl, ValueSetProvider.text(code), ValueSetProvider.text(display));
    }

    /** The metadata only: the concepts are served by $lookup and ValueSet/$expand, a full release has too many. */
    private static CodeSystem resource(CodeSystemData data) {
        CodeSystem cs = new CodeSystem();
        cs.setId(data.id());
        cs.setUrl(data.url());
        cs.setVersion(data.version());
        cs.setName(data.name());
        cs.setTitle(data.title());
        cs.setStatus(PublicationStatus.ACTIVE);
        cs.setDescription(data.description());
        cs.setCopyright(data.copyright());
        cs.setContent(CodeSystem.CodeSystemContentMode.NOTPRESENT);
        cs.setCount(data.concepts().size());
        return cs;
    }
}
