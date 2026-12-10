// One ConceptMap per file: BabelFSH 2.3.2 cannot parse a second ConceptMap Instance in the same file (see docs/BABELFSH.md).

Instance: local-lab-to-loinc-sued-lis
InstanceOf: ConceptMap
Usage: #definition
Title: "Local laboratory codes to LOINC: Klinikum Süd, LIS"
Description: "Approved mappings of the example hospital Süd, LIS, to LOINC. Example data."
* insert lab-to-loinc(sued, LIS, http://hospital.example.org/fhir/CodeSystem/sued/lis)
