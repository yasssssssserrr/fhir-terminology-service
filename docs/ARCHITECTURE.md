# Architecture

The service answers terminology questions for clinical data pipelines. Its first client is the [HL7 v2 → FHIR → OMOP pipeline](https://github.com/yasssssssserrr/hl7v2-fhir-omop-pipeline), whose terminology step turns a hospital's local laboratory code into LOINC.

```mermaid
flowchart LR
    subgraph Files["Terminology content"]
        S["bundled samples<br/>CSV + FHIR JSON"]
        R["release folder (optional)<br/>Loinc.csv, ClaML, RF2"]
    end
    subgraph Service["terminology service (Spring Boot)"]
        L["TerminologyLoader<br/>at startup"]
        St[("TerminologyStore<br/>in memory, read-only")]
        Op["TerminologyOperations<br/>expand, validate-code,<br/>lookup, translate"]
        P["HAPI RestfulServer<br/>/fhir/*"]
    end
    C["client<br/>(pipeline, FHIR validator, ...)"]

    S --> L
    R --> L
    L --> St
    St --> Op
    Op --> P
    P <-- "FHIR R4 JSON" --> C
```

## Packages

| Package | Responsibility |
|---|---|
| `de.ibourk.terminology` | `TerminologyStore` (code systems with their concepts, value sets, concept maps), Spring configuration |
| `…load` | Reads the sources into the store: sample CSVs, the official LOINC, RF2 and ClaML files, FHIR JSON resources, and the pipeline's mapping CSV as a ConceptMap |
| `…fhir` | `TerminologyOperations` holds the logic and knows nothing about HTTP; the three resource providers are thin HAPI adapters (parameters in, `Parameters` or resource out); `TerminologyCapabilityStatement` adds the identity and limits to HAPI's generated statement |

## Decisions

| Decision | Why |
|---|---|
| Java 17, Spring Boot 4, HAPI FHIR R4 | The stack of the pipeline; HAPI's `RestfulServer` gives content negotiation, `Parameters` binding, `OperationOutcome` errors and a CapabilityStatement that lists the operations from the code |
| Everything in memory, read once at startup | The data is a sample or one release; a terminology server for a full SNOMED CT with hierarchies would need an index or database, which this one deliberately does not have |
| Samples as plain CSV, releases in their official formats | A sample is easy to check and extend by hand; a release needs no conversion |
| A release replaces the sample of that system | Mixing sample and release concepts would make displays and counts depend on which file won |
| ValueSets and ConceptMaps are FHIR JSON files | They are the artefacts people exchange and review; adding one means adding a file |
| The local lab mapping stays a CSV and is converted | It is the reviewed table of the pipeline (status, version, pull-request review); the service serves it without a second copy of the truth |
| Only `APPROVED` mappings are served | The same rule as the pipeline: a proposed mapping must not reach the data |
| CodeSystem resources carry no concepts | A LOINC release has about 100,000; the concepts are reached through `$lookup` and `$expand` |
| Refusing unsupported value set constructs with 422 | An expansion that silently ignores a filter or an exclusion would be wrong without any sign |

## How the pipeline could call it

The pipeline's `LoincMap` reads `local-to-loinc.csv`. With this service, the same step is one `$translate` call per distinct local code (cache the answers; they change only when the mapping table does), and the LOINC display can come from the response. The pipeline is not changed by this repository; the call looks like this:

```bash
curl "http://localhost:8080/fhir/ConceptMap/\$translate?system=http://hospital.example.org/fhir/CodeSystem/sued/lis&code=GLYCO&targetsystem=http://loinc.org"
```

```json
{"resourceType":"Parameters","parameter":[
  {"name":"result","valueBoolean":true},
  {"name":"match","part":[
    {"name":"equivalence","valueCode":"equivalent"},
    {"name":"concept","valueCoding":{"system":"http://loinc.org","code":"4548-4","display":"Hemoglobin A1c/Hemoglobin.total in Blood"}},
    {"name":"source","valueUri":"https://github.com/yasssssssserrr/fhir-terminology-service/fhir/ConceptMap/local-lab-to-loinc"}]}]}
```

`result: false` is the pipeline's "no approved mapping": keep the local coding and let the dashboard list the code as awaiting review. The unit still comes from the match comment or the pipeline's own table; the ConceptMap maps codes, not units. The same server could serve as the terminology server of the HAPI FHIR Validator (the pipeline's MII profile test currently reports LOINC and UCUM as unknown code systems); that is not tried here.

## What a production deployment would add

Authentication and TLS; an index or database for a full release with hierarchies (`$subsumes`, `is-a` filters); several versions of a code system; a reload without restart; terminology capabilities; a reviewed, licensed ICD-10-GM to SNOMED CT map instead of the example.
