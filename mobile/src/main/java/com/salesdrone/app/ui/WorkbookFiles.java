package com.salesdrone.app.ui;

import android.util.Xml;

import com.salesdrone.app.WorkspaceToolActivity.Document;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Literal workbook cells. Formulas, hyperlinks and embedded objects are never evaluated. */
final class WorkbookFiles {
    static final String MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main",
            REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships",
            PKG = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final int ROWS = 5002, COLS = 200, MAX_CELLS = 250000;

    record Sheet(String name, List<List<String>> rows) {}

    static void read(NativeWorkspace n, Document file, Consumer<List<Sheet>> done) {
        IO.execute(
                () -> {
                    try {
                        List<Sheet> sheets = parse(file.name(), file.bytes());
                        deliver(n, () -> done.accept(sheets));
                    } catch (Exception e) {
                        deliver(n, () -> n.error(e.getMessage()));
                    }
                });
    }

    static void generate(NativeWorkspace n, Map<String, List<List<String>>> sheets, String name) {
        IO.execute(
                () -> {
                    try {
                        byte[] bytes = write(sheets);
                        deliver(n, () -> n.host.save(name, MIME, bytes));
                    } catch (Exception e) {
                        deliver(n, () -> n.error("The workbook could not be created."));
                    }
                });
    }

    private static void deliver(NativeWorkspace n, Runnable done) {
        n.host.runOnUiThread(
                () -> {
                    if (n.host.active()) done.run();
                });
    }

    static List<Sheet> parse(String name, byte[] bytes) throws Exception {
        if (name == null) throw new IOException("Choose a CSV or XLSX workbook.");
        if (name.toLowerCase(Locale.ROOT).endsWith(".csv"))
            return List.of(new Sheet("CSV", csv(new String(bytes, StandardCharsets.UTF_8))));
        if (!name.toLowerCase(Locale.ROOT).endsWith(".xlsx"))
            throw new IOException("Choose a CSV file or an Excel .xlsx workbook.");
        Map<String, byte[]> parts = new HashMap<>();
        int total = 0, count = 0;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zip.getNextEntry()) != null) {
                if (++count > 1000) throw new IOException("This workbook has too many parts.");
                String k = e.getName();
                boolean keep =
                        k.equals("xl/sharedStrings.xml")
                                || k.equals("xl/workbook.xml")
                                || k.equals("xl/_rels/workbook.xml.rels")
                                || k.matches("xl/worksheets/[^/]+\\.xml");
                var b = new ByteArrayOutputStream();
                int n;
                while ((n = zip.read(buf)) != -1) {
                    total += n;
                    if (total > 32 * 1024 * 1024)
                        throw new IOException("This workbook is too large to open on this device.");
                    if (keep) b.write(buf, 0, n);
                }
                if (keep) parts.put(k, b.toByteArray());
            }
        }
        var strings = new ArrayList<String>();
        if (parts.containsKey("xl/sharedStrings.xml")) {
            var x = xml(parts.get("xl/sharedStrings.xml"));
            StringBuilder word = new StringBuilder();
            for (int e = x.getEventType(); e != 1; e = x.next()) {
                if (e == 2 && x.getName().equals("si")) word.setLength(0);
                if (e == 2 && x.getName().equals("t")) word.append(x.nextText());
                if (e == 3 && x.getName().equals("si")) strings.add(word.toString());
            }
        }
        var rel = xml(parts.get("xl/_rels/workbook.xml.rels"));
        Map<String, String> targets = new HashMap<>();
        for (int e = rel.getEventType(); e != 1; e = rel.next())
            if (e == 2 && rel.getName().equals("Relationship")) {
                String target = attr(rel, "Target");
                if (!"External".equals(attr(rel, "TargetMode")))
                    targets.put(
                            attr(rel, "Id"),
                            target.startsWith("/") ? target.substring(1) : "xl/" + target);
            }
        var book = xml(parts.get("xl/workbook.xml"));
        List<Sheet> sheets = new ArrayList<>();
        int cells = 0;
        for (int e = book.getEventType(); e != 1; e = book.next())
            if (e == 2 && book.getName().equals("sheet")) {
                String path = targets.get(attr(book, "id"));
                if (path == null || !parts.containsKey(path)) continue;
                if (sheets.size() >= 30)
                    throw new IOException("Choose a workbook with 30 sheets or fewer.");
                var rows = worksheet(parts.get(path), strings);
                for (var row : rows) cells += row.size();
                if (cells > MAX_CELLS) throw new IOException("This workbook has too many cells.");
                sheets.add(new Sheet(attr(book, "name"), rows));
            }
        if (sheets.isEmpty()) throw new IOException("No worksheets were found.");
        return sheets;
    }

    private static String attr(XmlPullParser x, String key) {
        for (int i = 0; i < x.getAttributeCount(); i++)
            if (x.getAttributeName(i).equals(key)) return x.getAttributeValue(i);
        return "";
    }

    private static XmlPullParser xml(byte[] bytes) throws Exception {
        if (bytes == null) throw new IOException("This workbook is missing a required part.");
        XmlPullParser x = Xml.newPullParser();
        x.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        x.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        x.setInput(new ByteArrayInputStream(bytes), null);
        return x;
    }

    private static List<List<String>> worksheet(byte[] data, List<String> strings)
            throws Exception {
        var x = xml(data);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = null;
        int col = 0, cells = 0;
        String type = "";
        StringBuilder value = new StringBuilder();
        for (int e = x.getEventType(); e != 1; e = x.next()) {
            if (e == 2)
                switch (x.getName()) {
                    case "row" -> {
                        String ref = attr(x, "r");
                        int index = ref.isEmpty() ? rows.size() + 1 : Integer.parseInt(ref);
                        if (index > ROWS || index <= rows.size())
                            throw new IOException("Choose a sheet with up to 5,000 data rows.");
                        while (rows.size() < index - 1) rows.add(new ArrayList<>());
                        row = new ArrayList<>();
                        rows.add(row);
                    }
                    case "c" -> {
                        if (row == null) throw new IOException("Invalid cell placement.");
                        String ref = attr(x, "r");
                        col = 0;
                        for (char c : ref.toUpperCase(Locale.ROOT).toCharArray()) {
                            if (c < 'A' || c > 'Z') break;
                            col = col * 26 + c - 'A' + 1;
                            if (col > COLS)
                                throw new IOException("Choose a sheet with up to 200 columns.");
                        }
                        col = col == 0 ? row.size() : col - 1;
                        type = attr(x, "t");
                        value.setLength(0);
                    }
                    case "v", "t" -> value.append(x.nextText());
                    case "f", "hyperlink" ->
                            throw new IOException(
                                    "Replace spreadsheet formulas and hyperlinks with literal"
                                        + " values before importing.");
                }
            else if (e == 3 && x.getName().equals("c") && row != null) {
                if (col >= COLS || cells + Math.max(0, col + 1 - row.size()) > MAX_CELLS)
                    throw new IOException("This sheet has too many cells.");
                while (row.size() <= col) {
                    row.add("");
                    cells++;
                }
                String v = value.toString();
                if (type.equals("s") && !v.isEmpty()) v = strings.get(Integer.parseInt(v));
                row.set(col, v);
            }
        }
        return rows;
    }

    static List<List<String>> csv(String text) throws IOException {
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        int cells = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (quoted || cell.length() == 0) quoted = !quoted;
                else cell.append(c);
            } else if (!quoted && (c == ',' || c == '\r' || c == '\n')) {
                row.add(cell.toString());
                cell.setLength(0);
                if (++cells > MAX_CELLS || row.size() > COLS || rows.size() >= ROWS)
                    throw new IOException("This sheet exceeds the row or column limit.");
                if (c != ',') {
                    if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                    rows.add(row);
                    row = new ArrayList<>();
                }
            } else cell.append(c);
        }
        if (quoted) throw new IOException("A quoted CSV field is incomplete.");
        if (!row.isEmpty() || cell.length() > 0) {
            row.add(cell.toString());
            rows.add(row);
        }
        return rows;
    }

    static byte[] write(Map<String, List<List<String>>> sheets) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(bytes)) {
            int i = 0;
            StringBuilder sheetList = new StringBuilder(),
                    rels = new StringBuilder(),
                    types = new StringBuilder();
            for (var entry : sheets.entrySet()) {
                i++;
                String path = "worksheets/sheet" + i + ".xml";
                sheetList
                        .append("<sheet name=\"")
                        .append(android.text.TextUtils.htmlEncode(entry.getKey()))
                        .append("\" sheetId=\"")
                        .append(i)
                        .append("\" r:id=\"r")
                        .append(i)
                        .append("\"/>");
                rels.append("<Relationship Id=\"r")
                        .append(i)
                        .append("\" Type=\"")
                        .append(REL)
                        .append("/worksheet\" Target=\"")
                        .append(path)
                        .append("\"/>");
                types.append("<Override PartName=\"/xl/")
                        .append(path)
                        .append(
                                "\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
                z.putNextEntry(new ZipEntry("xl/" + path));
                XmlSerializer xml = Xml.newSerializer();
                xml.setOutput(z, "UTF-8");
                xml.startDocument("UTF-8", null);
                xml.startTag(null, "worksheet")
                        .attribute(null, "xmlns", MAIN)
                        .startTag(null, "sheetData");
                int rowNum = 0;
                for (var row : entry.getValue()) {
                    xml.startTag(null, "row").attribute(null, "r", Integer.toString(++rowNum));
                    for (String v : row) {
                        xml.startTag(null, "c")
                                .attribute(null, "t", "inlineStr")
                                .startTag(null, "is")
                                .startTag(null, "t")
                                .text(v.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", ""))
                                .endTag(null, "t")
                                .endTag(null, "is")
                                .endTag(null, "c");
                    }
                    xml.endTag(null, "row");
                }
                xml.endTag(null, "sheetData").endTag(null, "worksheet");
                xml.endDocument();
                xml.flush();
                z.closeEntry();
            }
            part(
                    z,
                    "xl/workbook.xml",
                    "<workbook xmlns=\""
                            + MAIN
                            + "\" xmlns:r=\""
                            + REL
                            + "\"><sheets>"
                            + sheetList
                            + "</sheets></workbook>");
            part(
                    z,
                    "xl/_rels/workbook.xml.rels",
                    "<Relationships xmlns=\"" + PKG + "\">" + rels + "</Relationships>");
            part(
                    z,
                    "_rels/.rels",
                    "<Relationships xmlns=\""
                            + PKG
                            + "\"><Relationship Id=\"r1\" Type=\""
                            + REL
                            + "/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            part(
                    z,
                    "[Content_Types].xml",
                    "<Types"
                        + " xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default"
                        + " Extension=\"rels\""
                        + " ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default"
                        + " Extension=\"xml\" ContentType=\"application/xml\"/><Override"
                        + " PartName=\"/xl/workbook.xml\""
                        + " ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                            + types
                            + "</Types>");
        }
        return bytes.toByteArray();
    }

    private static void part(ZipOutputStream z, String name, String xml) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(xml.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
