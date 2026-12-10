// One ConceptMap per file: BabelFSH 2.3.2 cannot parse a second ConceptMap Instance in the same file (see docs/BABELFSH.md).

Instance: local-lab-to-loinc-sued-poct
InstanceOf: ConceptMap
Usage: #definition
Title: "Local laboratory codes to LOINC: Klinikum Süd, POCT"
Description: "Approved mappings of the example hospital Süd, POCT, to LOINC. Example data."
* insert lab-to-loinc(sued, POCT, http://hospital.example.org/fhir/CodeSystem/sued/poct)
