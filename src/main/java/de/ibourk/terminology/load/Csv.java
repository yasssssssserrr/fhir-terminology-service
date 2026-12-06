package de.ibourk.terminology.load;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Streaming CSV reader: quoted fields, doubled quotes, line breaks inside quotes. The first row is the header. */
final class Csv {
    private Csv() {}

    static void read(Reader in, char separator, Consumer<Map<String, String>> rowHandler) throws IOException {
        List<String> header = null;
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        BufferedReader reader = new BufferedReader(in);
        int c;
        boolean first = true;
        while ((c = reader.read()) != -1) {
            if (first) {
                first = false;
                if (c == '﻿') continue; // byte order mark
            }
            if (quoted) {
                if (c != '"') {
                    field.append((char) c);
                    continue;
                }
                reader.mark(1);
                int next = reader.read();
                if (next == '"') {
                    field.append('"');
                } else {
                    quoted = false;
                    if (next != -1) reader.reset();
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == separator) {
                row.add(field.toString());
                field.setLength(0);
            } else if (c == '\n') {
                header = endRow(row, field, header, rowHandler);
                row = new ArrayList<>();
            } else if (c != '\r') {
                field.append((char) c);
            }
        }
        if (quoted) throw new IOException("CSV ends inside a quoted field");
        endRow(row, field, header, rowHandler);
    }

    private static List<String> endRow(List<String> row, StringBuilder field, List<String> header,
                                       Consumer<Map<String, String>> rowHandler) {
        row.add(field.toString());
        field.setLength(0);
        if (row.size() == 1 && row.get(0).isEmpty()) return header; // blank line
        if (header == null) return row;
        Map<String, String> record = new HashMap<>();
        for (int i = 0; i < header.size() && i < row.size(); i++) record.put(header.get(i), row.get(i));
        rowHandler.accept(record);
        return header;
    }
}
