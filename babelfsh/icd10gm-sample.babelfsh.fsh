// ICD-10-GM from the repository's ClaML test fixture, with the claml-bfarm plugin that BabelFSH's own
// ICD-10-GM example uses. The metadata is what the service serves when it loads this file as a release
// (see TerminologyLoader). The fixture is the only ClaML in the repository; the served sample is a CSV.

CodeSystem: ICD_10_GM
Id: icd-10-gm
Title: "ICD-10-GM"
Description: "ICD-10-GM from the ClaML test fixture of fhir-terminology-service, converted with BabelFSH for comparison."
* ^url = "http://fhir.de/CodeSystem/bfarm/icd-10-gm"
* ^version = "user-supplied"
* ^status = #active
* ^content = #complete
* ^copyright = "ICD-10-GM, Bundesinstitut fuer Arzneimittel und Medizinprodukte (BfArM). Use is subject to the BfArM terms of use."
// BabelFSH refuses properties that the plugin emits but the CodeSystem does not declare
* ^property[+].code = #kind
* ^property[=].type = #string
* ^property[+].code = #inclusion
* ^property[=].type = #string
/*^babelfsh
claml-bfarm
  --mode=ICD_10_GM
  --path='../src/test/resources/release/icd10gm/icd10gm-fixture-claml.xml'
^babelfsh*/
