# Architecture

The service answers terminology questions for clinical data pipelines. Its first client is the [HL7 v2 → FHIR → OMOP pipeline](https://github.com/yasssssssserrr/hl7v2-fhir-omop-pipeline), whose terminology step turns a hospital's local laboratory code into LOINC.

```mermaid
flowchart LR
    subgraph Files["Terminology content"]
        S["bundled samples<br/>CSV + FHIR JSON"]
        R["release folder (optional)<br/>Loinc.csv, ClaML, RF2"]
    end
    subgraph Service["terminology service (Spring Boot)"]
        L["TerminologyLoader<br/>row by row, at startup<br/>and on POST /admin/reload"]
        St[("TerminologyRegistry<br/>current TerminologyStore<br/>in memory, read-only")]
        Op["TerminologyOperations<br/>expand, validate-code (value set<br/>and code system), lookup,<br/>translate (forward, reverse)"]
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
| `de.ibourk.terminology` | `TerminologyStore` (code systems with their concepts, value sets, concept maps), `TerminologyRegistry` (holds the current store, swaps it on reload), the optional `/admin/reload` endpoint, Spring configuration |
| `…load` | Reads the sources into the store: sample CSVs, the official LOINC, RF2 and ClaML files, FHIR JSON resources, and the pipeline's mapping CSV as a ConceptMap |
| `…fhir` | `TerminologyOperations` holds the logic and knows nothing about HTTP; the three resource providers are thin HAPI adapters (parameters in, `Parameters` or resource out); `TerminologyCapabilityStatement` adds the identity and limits to HAPI's generated statement |

## Decisions

| Decision | Why |
|---|---|
| Java 17, Spring Boot 4, HAPI FHIR R4 | The stack of the pipeline; HAPI's `RestfulServer` gives content negotiation, `Parameters` binding, `OperationOutcome` errors and a CapabilityStatement that lists the operations from the code |
| Everything in memory, read at startup (and on an explicit reload) | The data is a sample or one release; a terminology server for a full SNOMED CT with hierarchies would need an index or database, which this one deliberately does not have |
| Samples as plain CSV, releases in their official formats | A sample is easy to check and extend by hand; a release needs no conversion |
| A release replaces the sample of that system | Mixing sample and release concepts would make displays and counts depend on which file won |
| ValueSets and ConceptMaps are FHIR JSON files | They are the artefacts people exchange and review; adding one means adding a file |
| The local lab mapping stays a CSV and is converted | It is the reviewed table of the pipeline (status, version, pull-request review); the service serves it without a second copy of the truth |
| Only `APPROVED` mappings are served | The same rule as the pipeline: a proposed mapping must not reach the data |
| CodeSystem resources carry no concepts | A LOINC release has about 100,000; the concepts are reached through `$lookup` and `$expand` |
| Value set filters are `=` and `regex` on `code` and `display`, plus `exclude` | They need only the code and display the service holds; `is-a` and property filters need a hierarchy, which it does not load, and are refused with 422 |
| Reload builds a new store and swaps it in | Requests see either the old or the new content, never a mix; a failed load leaves the old content in place. The endpoint is off by default and has no authentication |
| Release files are read row by row | A LOINC `Loinc.csv` is about 80 MB; only code and display are kept, not the other columns |
| `reverse=true` swaps source and target of the group and turns `wider` and `narrower` around | The ConceptMap is stored once; the way back needs no second map. A reverse result can have several matches, for example the local code of each hospital |
| Refusing unsupported value set constructs with 422 | An expansion that silently ignores a filter or an exclusion would be wrong without any sign |

## How the pipeline could call it

The pipeline's `LoincMap` reads `local-to-loinc.csv`. With this service, the same step is one `$translate` call per distinct local code (cache the answers; they change only when the mapping table does), and the LOINC display can come from the response. The reverse direction answers which local codes of every hospital map to a LOINC code (`...\$translate?system=http://loinc.org&code=4548-4&reverse=true`), which is what a data steward needs when reviewing a mapping. The pipeline is not changed by this repository; the call looks like this:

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

`result: false` is the pipeline's "no approved mapping": keep the local coding and let the dashboard list the code as awaiting review. The unit still comes from the match comment or the pipeline's own table; the ConceptMap maps codes, not units. The same server works as the terminology server of the [fhir-isik-mii-validator](https://github.com/yasssssssserrr/fhir-isik-mii-validator) CLI (`--tx-server`), tried once by hand on the sample data: it calls `CodeSystem/$validate-code`, a code of the sample passes, a wrong display is a warning with this server's message, and a code outside the sample is an error, so a real check needs a release. The pipeline's MII profile test, which reports LOINC and UCUM as unknown code systems, was not tried with it.

## What a production deployment would add

Authentication and TLS (the reload endpoint above in particular); an index or database for a full release with hierarchies (`$subsumes`, `is-a` filters); several versions of a code system; a reload without restart; terminology capabilities; a reviewed, licensed ICD-10-GM to SNOMED CT map instead of the example.
