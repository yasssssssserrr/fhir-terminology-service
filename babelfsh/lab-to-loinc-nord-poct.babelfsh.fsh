// One ConceptMap per file: BabelFSH 2.3.2 cannot parse a second ConceptMap Instance in the same file (see docs/BABELFSH.md).

Instance: local-lab-to-loinc-nord-poct
InstanceOf: ConceptMap
Usage: #definition
Title: "Local laboratory codes to LOINC: Klinikum Nord, POCT"
Description: "Approved mappings of the example hospital Nord, POCT, to LOINC. Example data."
* insert lab-to-loinc(nord, POCT, http://hospital.example.org/fhir/CodeSystem/nord/poct)
