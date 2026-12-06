package de.ibourk.terminology.load;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Readers for the files of the official releases, and for the samples. Each returns code to display, sorted by code. */
final class ReleaseReaders {
    private static final String RF2_FSN = "900000000000003001";
    private static final Pattern SEMANTIC_TAG = Pattern.compile("\\s*\\([^()]*\\)$");

    private ReleaseReaders() {}

    /** The bundled samples: a CSV with the columns {@code code} and {@code display}. */
    static Map<String, String> sample(Reader in) throws IOException {
        Map<String, String> concepts = new TreeMap<>();
        Csv.read(in, ',', r -> concepts.put(r.get("code"), r.get("display")));
        return concepts;
    }

    /** LOINC: {@code Loinc.csv} of the official download (LOINC_NUM, LONG_COMMON_NAME). */
    static Map<String, String> loinc(Reader in) throws IOException {
        Map<String, String> concepts = new TreeMap<>();
        Csv.read(in, ',', r -> concepts.put(r.get("LOINC_NUM"), r.get("LONG_COMMON_NAME")));
        return concepts;
    }

    /**
     * SNOMED CT: the RF2 description snapshot ({@code sct2_Description_Snapshot-*.txt}, tab separated). The display is
     * the active English fully specified name without its semantic tag.
     */
    static Map<String, String> snomed(Reader in) throws IOException {
        Map<String, String> concepts = new TreeMap<>();
        Csv.read(in, '\t', r -> {
            if ("1".equals(r.get("active")) && RF2_FSN.equals(r.get("typeId")) && "en".equals(r.get("languageCode"))) {
                concepts.put(r.get("conceptId"), SEMANTIC_TAG.matcher(r.get("term")).replaceFirst(""));
            }
        });
        return concepts;
    }

    /** ICD-10-GM: the ClaML file of the BfArM; the preferred label of every class of kind {@code category}. */
    static Map<String, String> icd10gm(InputStream in) throws IOException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        Map<String, String> concepts = new TreeMap<>();
        try {
            XMLStreamReader xml = factory.createXMLStreamReader(in);
            String code = null;
            boolean category = false;
            boolean preferred = false;
            boolean inLabel = false;
            StringBuilder label = new StringBuilder();
            while (xml.hasNext()) {
                int event = xml.next();
                if (event == XMLStreamConstants.START_ELEMENT) {
                    switch (xml.getLocalName()) {
                        case "Class" -> {
                            code = xml.getAttributeValue(null, "code");
                            category = "category".equals(xml.getAttributeValue(null, "kind"));
                            label.setLength(0);
                        }
                        case "Rubric" -> preferred = "preferred".equals(xml.getAttributeValue(null, "kind"));
                        case "Label" -> inLabel = preferred;
                        default -> { }
                    }
                } else if (event == XMLStreamConstants.CHARACTERS && inLabel) {
                    label.append(xml.getText());
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    switch (xml.getLocalName()) {
                        case "Label" -> inLabel = false;
                        case "Rubric" -> preferred = false;
                        case "Class" -> {
                            if (category && code != null && label.length() > 0) {
                                concepts.put(code, label.toString().trim().replaceAll("\\s+", " "));
                            }
                            code = null;
                        }
                        default -> { }
                    }
                }
            }
        } catch (XMLStreamException e) {
            throw new IOException("Not a readable ClaML file: " + e.getMessage(), e);
        }
        return concepts;
    }
}
