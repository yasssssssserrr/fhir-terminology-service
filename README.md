# FHIR terminology service

[![CI](https://github.com/yasssssssserrr/fhir-terminology-service/actions/workflows/ci.yml/badge.svg)](https://github.com/yasssssssserrr/fhir-terminology-service/actions/workflows/ci.yml)

A small FHIR R4 terminology server for the three code systems of German clinical data: LOINC, SNOMED CT and ICD-10-GM. It answers five operations over HTTP and describes itself in a CapabilityStatement:

| Operation | What it does |
|---|---|
| `ValueSet/$expand` | The concepts of a value set, with text `filter`, `count` and `offset` |
| `ValueSet/$validate-code` | Is this code (and display) in the value set? |
| `CodeSystem/$lookup` | The display text of a code |
| `CodeSystem/$validate-code` | Is this code (and display) in the code system? The call HAPI-based validators make |
| `ConceptMap/$translate` | A code of one system to another: local laboratory code to LOINC, ICD-10-GM to SNOMED CT; with `reverse=true` the way back |

It is the terminology step for the [HL7 v2 → FHIR → OMOP pipeline](https://github.com/yasssssssserrr/hl7v2-fhir-omop-pipeline), which maps local laboratory codes to LOINC with a reviewed mapping table. Here the same table is served as a ConceptMap, next to code systems and value sets, so other systems can ask instead of reading a CSV. The [architecture document](docs/ARCHITECTURE.md) shows the calls.

**Stack:** Java 17, Spring Boot 4, HAPI FHIR 9 (R4 server)

## The data is a sample

LOINC, SNOMED CT and ICD-10-GM are licensed. **This repository contains only a small sample of each, not the code systems.** The service is meant to run on a release you download yourself (next section).

| Code system | Concepts in the sample | Checked against | Files |
|---|---|---|---|
| LOINC | 29 laboratory tests (the ones of the pipeline's mapping table plus creatinine, urea, eGFR, glucose and HbA1c variants) | the concept pages at [loinc.org](https://loinc.org); display is the *Long Common Name* | [`loinc.csv`](src/main/resources/terminology/sample/loinc.csv) |
| ICD-10-GM | 21 codes (chronic kidney disease, lipid and electrolyte disorders, anaemia, heart failure, pneumonia, COVID-19) | the 2025 version in the [BfArM code search](https://klassifikationen.bfarm.de/icd-10-gm/kode-suche/htmlgm2025/); only codes that appear there as complete codes, so the codes that need a fifth digit (for example diabetes `E11.-`) are left out | [`icd10gm.csv`](src/main/resources/terminology/sample/icd10gm.csv) |
| SNOMED CT | 23 concepts matching the ICD-10-GM sample, plus diabetes and hypertension | the concept names in [OHDSI Athena](https://athena.ohdsi.org). The SNOMED International browser refused automated access, and its terms were not accepted on anyone's behalf, so **the displays are not checked against it** | [`snomed.csv`](src/main/resources/terminology/sample/snomed.csv) |

Every code of the value sets and concept maps is in these samples, which a test checks. The `CodeSystem` resources say `version: sample` and carry the copyright statements. Using SNOMED CT in Germany needs an affiliate licence from the National Release Center at BfArM; this repository is not legal advice.

One finding from the check: the pipeline maps eGFR (MDRD) to LOINC `33914-3`, which loinc.org currently lists as *Discouraged*. It is in the sample because the pipeline uses it.

### Use a release instead

Download the releases you are licensed for and put them in a folder:

```
releases/
  loinc/Loinc.csv                                    # LOINC table CSV: LOINC_NUM, LONG_COMMON_NAME
  icd10gm/icd10gm2025syst_claml_....xml              # BfArM ClaML; every class of kind "category"
  snomed/sct2_Description_Snapshot-en_INT_....txt    # RF2; active English fully specified names, without the semantic tag
  valuesets/*.json  conceptmaps/*.json               # optional: your own resources
  local-to-loinc.csv                                 # optional: replaces the bundled local mapping table
```

Each system with a file in its folder replaces its sample; the others stay samples. Set `TERMINOLOGY_RELEASE_DIR=releases` (or `terminology.release-dir`) and start the server. Startup logs what was loaded and warns about value set codes that the loaded release does not contain; those are left out of expansions. The files are read row by row (the `Loinc.csv` is never held as a whole; only code and display of each concept are kept).

**Reload without a restart.** With `TERMINOLOGY_ADMIN_RELOAD_ENABLED=true`, `POST /admin/reload` re-reads the folder, swaps the whole content in one step and answers with the loaded counts. If loading fails, the previous content stays and the call answers 500. The endpoint has no authentication and is off by default; keep it off or behind a gateway.

## Run it

```bash
docker compose up --build
```

or, with Java 17+:

```bash
./mvnw spring-boot:run
```

The server listens on <http://localhost:8080/fhir>.

```bash
B=http://localhost:8080/fhir

# CapabilityStatement
curl "$B/metadata"

# the HbA1c and glucose tests of a value set, page of 2
curl "$B/ValueSet/lab-diabetes/\$expand?count=2"

# is 4548-4 in the value set?
curl "$B/ValueSet/lab-diabetes/\$validate-code?system=http://loinc.org&code=4548-4"

# what is SNOMED 709044004?
curl "$B/CodeSystem/\$lookup?system=http://snomed.info/sct&code=709044004"

# code system validation, and a code that is not in it
curl "$B/CodeSystem/\$validate-code?url=http://loinc.org&code=2339-0&display=Glucose%20%5BMass/volume%5D%20in%20Blood"

# Klinikum Nord's local code HBA1C to LOINC, and ICD-10-GM N18.3 to SNOMED CT
curl "$B/ConceptMap/\$translate?system=http://hospital.example.org/fhir/CodeSystem/nord/lis&code=HBA1C"
curl "$B/ConceptMap/\$translate?system=http://fhir.de/CodeSystem/bfarm/icd-10-gm&code=N18.3"

# the way back: which local codes map to LOINC 4548-4?
curl "$B/ConceptMap/\$translate?system=http://loinc.org&code=4548-4&reverse=true"
```

Operations also take `POST` with a `Parameters` resource, and the type-level calls take `url=` to name the value set or concept map (`ValueSet/{id}/$expand` works as well). `CodeSystem`, `ValueSet` and `ConceptMap` can be read by id and searched by `url`. Responses are `application/fhir+json` by default; errors are `OperationOutcome`s (404 unknown value set, code or system, 400 missing parameters, 422 an expansion that is too large without `count` or an unsupported value set construct).

`$translate` returns one `match` per mapping. Besides `equivalence`, `concept` and `source`, a match carries a `comment` part with the mapping's comment, which for the laboratory mappings is the UCUM unit. R4 does not define that part for `$translate`; strict clients ignore it. With `reverse=true`, `system` and `code` are a target code, the matches are source codes, `targetsystem` restricts their system, and `wider` and `narrower` are swapped.

### What is served

| Resource | Ids |
|---|---|
| CodeSystem (metadata only; use `$lookup` and `$expand` for the concepts) | `loinc`, `snomed-ct`, `icd-10-gm` |
| ValueSet (examples) | `lab-diabetes`, `lab-renal-function`, `ckd-icd10gm`, `ckd-snomed`, `snomed-all`, `ckd-icd10gm-regex` (include filter), `ckd-icd10gm-staged` (include filter and exclude) |
| ConceptMap | `local-lab-to-loinc`, `icd10gm-to-snomed-example` |

**`local-lab-to-loinc`** is generated from [`local-to-loinc.csv`](src/main/resources/terminology/local-to-loinc.csv), a copy of the reviewed mapping table of the pipeline: two synthetic hospitals, their LIS and POCT systems. Only `APPROVED` rows become mappings, as in the pipeline, so the pending `ACR-U` of Klinikum Süd answers `result: false`. Each mapping carries its UCUM unit as a comment. The local code systems are `http://hospital.example.org/fhir/CodeSystem/{hospital}/{source}`, as in the pipeline.

**`icd10gm-to-snomed-example`** is not an official map. I looked for a published ICD-10-GM to SNOMED CT map with open terms and found none (a search turned up studies that use such maps but no downloadable, openly licensed one). The example is a hand-made illustration for 19 of the sample codes; its equivalence values are my judgement, not clinically validated, and it is marked `experimental` in the resource. Do not use it for patient data.

## Tests

```bash
./mvnw verify
```

56 tests: the CSV, RF2 and ClaML readers on small fixtures in the official file formats, the consistency of the samples (every referenced code exists), the loader on a release folder and on a generated 200,000-row `Loinc.csv`, value set filters and excludes, reload and failed reload, forward and reverse translation, and HTTP tests against the running server on a random port for every operation, its error cases (unknown value set, code and system, missing parameters, negative paging), `POST` with `Parameters`, the CapabilityStatement, and a server started on a release folder. CI runs the build and a Docker Compose smoke test of the operations.

## Limits

- **Samples, not code systems.** Out of the box the service knows 29 LOINC, 21 ICD-10-GM and 23 SNOMED CT concepts. Nothing here replaces a licensed release.
- **The release loaders are tested on small fixtures, not on a full release.** The LOINC, RF2 and ClaML readers follow the documented file formats, but I did not download the complete releases to try them. A real release may need a fix; the LOINC `Loinc.csv` is about 80 MB and is read into memory.
- **Not implemented:** `$subsumes`, `$closure`, `$find-matches`, `$batch-validate-code`, `TerminologyCapabilities`, ConceptMap `unmapped` rules and `dependsOn`.
- **No hierarchies, properties, designations or translations.** Only code and one display text per concept. `$lookup` returns `name`, `version` and `display`. SNOMED CT displays of a loaded release are the English fully specified name without its tag, not necessarily the preferred term; a language reference set is not evaluated.
- **Value sets:** `compose.include` and `compose.exclude` with a system and a list of concepts or a whole system, narrowed by filters on `code` or `display` with `=` or `regex` (the regular expression must match the whole value; several filters are combined with AND). Everything else is refused with 422: `is-a`, `descendent-of` and the other operators, filters on properties, and `valueSet` references. Regular expressions come from value set files you supply, so treat those files as trusted. An expansion over 1000 concepts needs `count`.
- **`$validate-code` needs a system** (or a `coding`), on value sets and on code systems; it does not infer it. A wrong display makes the result `false`, comparing case-insensitively and ignoring extra white space. No `inferSystem`, no version parameters, no `abstract`.
- **Reads are whole resources:** CodeSystems are returned without their concepts (`content: not-present`).
- **One version per code system**, held in memory (code and display of every concept, so a full LOINC release needs a few hundred MB of heap at most; not measured on a real release). A reload replaces everything; there is no persistence.
- **No authentication or TLS**, as with the pipeline's own server; put it behind a gateway before sharing it. The licences of the code systems usually forbid serving them to unlicensed users.

## Related projects

The local lab mapping is a copy of the table of [hl7v2-fhir-omop-pipeline](https://github.com/yasssssssserrr/hl7v2-fhir-omop-pipeline), which does not call this service. [fhir-isik-mii-validator](https://github.com/yasssssssserrr/fhir-isik-mii-validator) can use a terminology server through `--tx-server`. Tried once by hand with the validator's CLI against the sample data: known codes pass, a wrong display is a warning, codes outside the sample are errors. See [how the projects relate](https://github.com/yasssssssserrr/yasssssssserrr#how-the-projects-relate).

## License

[MIT](LICENSE) © Yasser Ibourk. The MIT licence covers the code in this repository, not the terminology content: see the copyright statements in the `CodeSystem` resources.
