# BabelFSH on this repository's sources

[BabelFSH](https://gitlab.com/mii-termserv/babelfsh) converts terminology source files to FHIR resources: you write the metadata in FHIR Shorthand and name a plugin in a comment, and the plugin reads the file (Wiedekopf et al., *BabelFSH — a toolkit for an effective HL7 FHIR-based terminology provision*, J Biomed Semantics 2025, 16:19, [doi:10.1186/s13326-025-00343-4](https://doi.org/10.1186/s13326-025-00343-4)). The paper's claim is that any terminology converts the same way. This is a small try of that claim: the two sources this service reads with hand-written code were run through BabelFSH, and the results were compared. The service itself does not use BabelFSH.

**Version and Java.** BabelFSH v2.3.2 (upstream GitLab, Apache 2.0), the release jar from the GitLab package registry, SHA-256 `d0c21d1c…eec8`. The jar is compiled for **Java 25** (class file version 69, `Build-Jdk-Spec: 25`), not Java 21 as the 1.3.1 build was, so the CI job runs it on Java 25. The service stays on Java 17.

## What was converted

| Source | FSH | Plugin | Output |
|---|---|---|---|
| ClaML test fixture [`icd10gm-fixture-claml.xml`](../src/test/resources/release/icd10gm/icd10gm-fixture-claml.xml) (3 classes) | [`icd10gm-sample.babelfsh.fsh`](../babelfsh/icd10gm-sample.babelfsh.fsh) | `claml-bfarm --mode=ICD_10_GM`, as in BabelFSH's own ICD-10-GM example | 1 CodeSystem |
| Lab mapping table [`local-to-loinc.csv`](../src/main/resources/terminology/local-to-loinc.csv) (42 rows, 41 approved) | [`lab-to-loinc.babelfsh.fsh`](../babelfsh/lab-to-loinc.babelfsh.fsh) (RuleSet) and four `lab-to-loinc-*.babelfsh.fsh` | `csv` ConceptMap plugin, `--fhir-compatibility=R4` | 4 ConceptMaps |

The fixture is the only ClaML file in the repository; the ICD-10-GM sample the service serves by default is a CSV. No BfArM catalogue was downloaded or converted, and the output is not committed.

Run it yourself (Java 25 for BabelFSH, then Java 17 for the comparison):

```bash
java -jar babelfsh-v2.3.2.jar convert -i babelfsh -o target/babelfsh
./mvnw test -Dtest=BabelFshComparisonTest -Dbabelfsh.output=target/babelfsh
```

[`BabelFshComparisonTest`](../src/test/java/de/ibourk/terminology/load/BabelFshComparisonTest.java) lists every difference and checks it against the expected list below, so a change on either side fails it. It is skipped in the normal build. The `babelfsh` CI job fetches the pinned jar, checks the checksum, converts and runs the test.

## What matched

- **ICD-10-GM metadata:** url, version (`user-supplied`, as the service serves a ClaML release), name, title, status and copyright, as written in the FSH.
- **ICD-10-GM codes and displays** of the two categories, except the display below.
- **ConceptMap:** all 41 approved mappings: source system, source code and display, target system, target code, equivalence. The pending row is left out on both sides. Resource-level metadata of the ConceptMaps (url, title, the top-level `target` the service sets) is not compared, since the shapes differ anyway.

## What differed

| Difference | Why |
|---|---|
| BabelFSH has the chapter `IV`; the service has only `E11` and `E11.9` | The service keeps only classes of kind `category`. BabelFSH keeps all classes and adds a `kind` property. |
| `E11.9` display: service *Fixture Kode mit Verweis und Zeilenumbruch*, BabelFSH *Fixture Kode mit und Zeilenumbruch* | The label contains a `<Reference>` element. The service keeps its text; BabelFSH drops it and leaves *mit und*. Neither was checked against a real BfArM file, so I do not know which BfArM intends. |
| BabelFSH has `parent`/`child` properties (from `SuperClass`/`SubClass`); the service has no hierarchy | The service reads code and display only (see the README's limits). BabelFSH's hierarchy matches the fixture. |
| BabelFSH has an `inclusion` property on `E11` and a `definition` equal to the display on every concept | The claml-bfarm plugin maps rubrics to properties and copies the display to `definition`. The service ignores other rubrics. |
| 4 ConceptMaps with one group each instead of 1 ConceptMap with 4 groups, and other URLs | The csv plugin takes the source system from one column or as a fixed value. The table has `hospital` and `source` but no URI column, and it is a copy of the pipeline's table, so I did not add one. One ConceptMap per hospital and source, filtered with `--concept-filter`. |
| No target comments in BabelFSH (service: `UCUM unit: mg/dL` etc. on all 41) | A BabelFSH bug, see below. |

## Problems found in BabelFSH 2.3.2

Not reported upstream yet. Each is reproducible with the files in `babelfsh/`.

1. **R4/R4B ConceptMaps lose `--comment-column`.** In `ConceptMapGroupElementTargetContainer.toR4B()` (`api/.../content_containers/cm/ConceptMapGroupContainer.kt`) the line is `this.comment = comment`, which assigns the target's own empty comment to itself; `toR5()` uses `targetComment`. Reproduce: convert `babelfsh/` as above; no `comment` in any `cm-*.json`. With `--fhir-compatibility=BOTH --fixed-relationship-r5=equivalent` and `convert --r5`, all 15 targets of `nord-lis` have their comment.
2. **`--fhir-compatibility=R5` cannot be used.** In `CsvConceptMapPlugin.validateDependentArguments` the R5 branch fails with *Cannot specify --relationship-column-r5/--fixed-relationship-r5 if only R5 is supported* when a relationship is given (tried), and, from the source, with *Must specify …* when none is. Reproduce: replace `R4` by `R5` and `--fixed-equivalence-r4=equivalent` by `--fixed-relationship-r5=equivalent` in the RuleSet.
3. **Only one ConceptMap `Instance` per file.** `FshGrammarService.exitInstance` does not reset the current resource, unlike `exitCodeSystem`, so a second `Instance` in the same file fails with *Unable to parse FSH. Mode is already set to ConceptMap*. That is why the four maps are four files.

Errors and messages on the way:

- A ClaML file without `ClassKinds`/`RubricKinds` (the original fixture of this repository, which the ClaML DTD does not allow but the service read) ends in a `NullPointerException`: *Cannot invoke "…RubricKinds.getRubricKind()" because the return value of "…ClaML.getRubricKinds()" is null*. I added the elements the DTD requires (`Identifier`, `Title`, `ClassKinds`, `RubricKinds`) and `SuperClass`/`SubClass` to the fixture.
- The plugin comment placed before the `CodeSystem:` line gives an ANTLR *extraneous input* message and then *does not have a plugin comment*. It has to come inside the CodeSystem (or a RuleSet it inserts), after the header.
- Properties that the plugin emits must be declared in the FSH (`kind`, `inclusion`), found one per run. The message itself names the property and examples, which is good.
- BabelFSH writes FHIR R4B (`--r4b` is the default and there is no R4 switch). These resources parse as R4 with HAPI, which the comparison test does.

## Effort compared with the hand-written readers

| | Hand-written | BabelFSH |
|---|---|---|
| ICD-10-GM | `ReleaseReaders.icd10gm`, 46 lines of StAX, category displays only | 23 lines of FSH, including the property declarations; hierarchy and rubrics come with the plugin |
| Lab map | `LocalLabMap`, 56 lines (plus the shared 69-line CSV reader) | 24 lines of RuleSet plus 4 × 8 lines; no comments in R4 (bug 1) |

The FSH is shorter and gives more (hierarchy, properties) for ClaML. Getting it to run took longer than the line counts suggest: the three bugs and the messages above each needed the BabelFSH source to understand. The jar is 223 MB and needs Java 25.

## Should the service switch to BabelFSH?

Not now. The service loads releases at startup and on `/admin/reload`, in memory, on Java 17. BabelFSH is a build-time converter that writes JSON files, so switching would mean a second step and loading CodeSystem JSON instead of the release files. The ConceptMap path needs bug 1 fixed before it can replace `LocalLabMap`, and the 4-maps-instead-of-1 shape needs either a URI column in the table or a plugin option to build it. For ClaML, BabelFSH is the better reader when the service needs hierarchy or properties (`$subsumes`, `is-a` filters), which it does not support today. Then converting the user's BfArM release with BabelFSH ahead of time, and loading the CodeSystem JSON, would be worth trying, starting with the `<Reference>` display question above on a real file.
