package de.ibourk.terminology.fhir;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.server.RestfulServer;
import de.ibourk.terminology.TerminologyStore;
import java.util.List;

/** The FHIR endpoint: HAPI's RestfulServer with the three resource providers. */
public class FhirServlet extends RestfulServer {
    private final transient TerminologyStore store;

    public FhirServlet(TerminologyStore store) {
        super(FhirContext.forR4Cached());
        this.store = store;
    }

    @Override
    protected void initialize() {
        var operations = new TerminologyOperations(store);
        setResourceProviders(List.of(new ValueSetProvider(store, operations), new CodeSystemProvider(store, operations),
                new ConceptMapProvider(store, operations)));
        setServerConformanceProvider(new TerminologyCapabilityStatement(this, store));
        setDefaultResponseEncoding(EncodingEnum.JSON);
        setServerName("fhir-terminology-service");
    }
}
