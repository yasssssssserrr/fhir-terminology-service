package de.ibourk.terminology.fhir;

import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.RestfulServer;
import ca.uhn.fhir.rest.server.provider.ServerCapabilityStatementProvider;
import de.ibourk.terminology.TerminologyRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.hl7.fhir.instance.model.api.IBaseConformance;
import org.hl7.fhir.r4.model.CapabilityStatement;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;

/** HAPI's generated CapabilityStatement (resources, interactions and operations from the providers), with the service's identity and limits. */
class TerminologyCapabilityStatement extends ServerCapabilityStatementProvider {
    private final TerminologyRegistry registry;

    TerminologyCapabilityStatement(RestfulServer server, TerminologyRegistry registry) {
        super(server);
        this.registry = registry;
    }

    @Override
    public IBaseConformance getServerConformance(HttpServletRequest request, RequestDetails requestDetails) {
        CapabilityStatement cs = (CapabilityStatement) super.getServerConformance(request, requestDetails);
        cs.setName("FhirTerminologyService");
        cs.setTitle("FHIR terminology service");
        cs.setStatus(PublicationStatus.DRAFT);
        cs.setExperimental(true);
        cs.setPublisher("Yasser Ibourk");
        cs.setDescription("Small FHIR R4 terminology server: ValueSet $expand and $validate-code, CodeSystem $lookup, "
                + "ConceptMap $translate over LOINC and ICD-10-GM samples, and SNOMED CT when a release is supplied. Not implemented: $subsumes, $closure, "
                + "hierarchies, properties, designations, multiple versions, value set filters and exclusions. Code "
                + "systems: " + describe() + ".");
        return cs;
    }

    private String describe() {
        return String.join("; ", registry.store().codeSystems().stream()
                .map(c -> c.title() + " " + c.version() + " (" + c.concepts().size() + " concepts)").toList());
    }
}
