// The local laboratory mapping table (a copy of the hl7v2-fhir-omop-pipeline table) with the csv ConceptMap
// plugin, R4. The table has hospital and source columns but no system URI column, and the plugin takes the
// source system either from one column or as a fixed value, so each hospital/source pair is its own
// ConceptMap here (lab-to-loinc-*.babelfsh.fsh). The service builds one ConceptMap with four groups (LocalLabMap).

RuleSet: lab-to-loinc(hospital, source, system)
* url = "https://github.com/yasssssssserrr/fhir-terminology-service/fhir/ConceptMap/local-lab-to-loinc-{hospital}-{source}"
* name = "LocalLabToLoinc"
* status = #draft
* experimental = true
/*^babelfsh
csv
  --path='../src/main/resources/terminology/local-to-loinc.csv'
  --fhir-compatibility=R4
  --source-code-column=local_code
  --source-display-column=local_display
  --target-code-column=loinc
  --fixed-source-system='{system}'
  --fixed-target-system='http://loinc.org'
  --fixed-equivalence-r4=equivalent
  --comment-column=ucum
  --concept-filter=[{"column":"status","operator":"=","comparison":"APPROVED"},{"column":"hospital","operator":"=","comparison":"{hospital}"},{"column":"source","operator":"=","comparison":"{source}"}]
^babelfsh*/

