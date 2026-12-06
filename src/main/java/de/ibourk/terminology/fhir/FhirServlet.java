package de.ibourk.terminology.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.server.RestfulServer;
import de.ibourk.terminology.TerminologyRegistry;
import java.util.List;

/** The FHIR endpoint: HAPI's RestfulServer with the three resource providers. */
public class FhirServlet extends RestfulServer {
    private final transient TerminologyRegistry registry;

    public FhirServlet(TerminologyRegistry registry) {
        super(FhirContext.forR4Cached());
        this.registry = registry;
    }

    @Override
    protected void initialize() {
        var operations = new TerminologyOperations(registry);
        setResourceProviders(List.of(new ValueSetProvider(registry, operations), new CodeSystemProvider(registry, operations),
                new ConceptMapProvider(registry, operations)));
        setServerConformanceProvider(new TerminologyCapabilityStatement(this, registry));
        setDefaultResponseEncoding(EncodingEnum.JSON);
        setServerName("fhir-terminology-service");
    }
}
