package de.ibourk.terminology.fhir;

import ca.uhn.fhir.rest.annotation.IdParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.annotation.OptionalParam;
import ca.uhn.fhir.rest.annotation.Read;
import ca.uhn.fhir.rest.annotation.Search;
import ca.uhn.fhir.rest.param.UriParam;
import ca.uhn.fhir.rest.server.IResourceProvider;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import de.ibourk.terminology.TerminologyRegistry;
import java.util.List;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;
import org.hl7.fhir.r4.model.ValueSet;

class ValueSetProvider implements IResourceProvider {
    private final TerminologyRegistry registry;
    private final TerminologyOperations operations;

    ValueSetProvider(TerminologyRegistry registry, TerminologyOperations operations) {
        this.registry = registry;
        this.operations = operations;
    }

    @Override
    public Class<ValueSet> getResourceType() {
        return ValueSet.class;
    }

    @Read
    public ValueSet read(@IdParam IdType id) {
        return registry.store().valueSetById(id.getIdPart()).map(ValueSet::copy)
                .orElseThrow(() -> new ResourceNotFoundException(id));
    }

    @Search
    public List<ValueSet> search(@OptionalParam(name = "url") UriParam url) {
        return registry.store().valueSets().stream()
                .filter(v -> url == null || url.getValue().equals(v.getUrl())).map(ValueSet::copy).toList();
    }

    @Operation(name = "$expand", idempotent = true)
    public ValueSet expand(@OperationParam(name = "url") UriType url, @OperationParam(name = "filter") StringType filter,
                           @OperationParam(name = "count") IntegerType count,
                           @OperationParam(name = "offset") IntegerType offset) {
        if (url == null) throw new InvalidRequestException("url is required on the type level; or use ValueSet/{id}/$expand");
        return operations.expand(byUrl(url), text(filter), number(count), number(offset));
    }

    @Operation(name = "$expand", idempotent = true)
    public ValueSet expandInstance(@IdParam IdType id, @OperationParam(name = "filter") StringType filter,
                                   @OperationParam(name = "count") IntegerType count,
                                   @OperationParam(name = "offset") IntegerType offset) {
        return operations.expand(read(id), text(filter), number(count), number(offset));
    }

    @Operation(name = "$validate-code", idempotent = true)
    public Parameters validateCode(@OperationParam(name = "url") UriType url, @OperationParam(name = "code") StringType code,
                                   @OperationParam(name = "system") UriType system,
                                   @OperationParam(name = "display") StringType display,
                                   @OperationParam(name = "coding") Coding coding) {
        if (url == null) throw new InvalidRequestException("url is required on the type level; or use ValueSet/{id}/$validate-code");
        return validate(byUrl(url), code, system, display, coding);
    }

    @Operation(name = "$validate-code", idempotent = true)
    public Parameters validateCodeInstance(@IdParam IdType id, @OperationParam(name = "code") StringType code,
                                           @OperationParam(name = "system") UriType system,
                                           @OperationParam(name = "display") StringType display,
                                           @OperationParam(name = "coding") Coding coding) {
        return validate(read(id), code, system, display, coding);
    }

    private Parameters validate(ValueSet vs, StringType code, UriType system, StringType display, Coding coding) {
        if (coding != null) {
            return operations.validateCode(vs, coding.getSystem(), coding.getCode(), coding.hasDisplay() ? coding.getDisplay() : text(display));
        }
        return operations.validateCode(vs, system == null ? null : system.getValue(), text(code), text(display));
    }

    private ValueSet byUrl(UriType url) {
        return registry.store().valueSet(url.getValue())
                .orElseThrow(() -> new ResourceNotFoundException("Unknown value set " + url.getValue()));
    }

    static String text(StringType value) {
        return value == null ? null : value.getValue();
    }

    static Integer number(IntegerType value) {
        return value == null ? null : value.getValue();
    }
}
