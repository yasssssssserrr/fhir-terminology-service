// One ConceptMap per file: BabelFSH 2.3.2 cannot parse a second ConceptMap Instance in the same file (see docs/BABELFSH.md).

Instance: local-lab-to-loinc-nord-lis
InstanceOf: ConceptMap
Usage: #definition
Title: "Local laboratory codes to LOINC: Klinikum Nord, LIS"
Description: "Approved mappings of the example hospital Nord, LIS, to LOINC. Example data."
* insert lab-to-loinc(nord, LIS, http://hospital.example.org/fhir/CodeSystem/nord/lis)
