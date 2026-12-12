package com.salesdrone.app.ui;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.*;
import java.util.*;
import java.util.zip.*;

public class WorkbookFilesTest {
    @Test
    public void nativeExcelRoundTripPreservesRowsSheetsAndLiteralCharacters() throws Exception {
        Map<String, List<List<String>>> tables = new LinkedHashMap<>();
        tables.put(
                "Leads",
                List.of(
                        List.of("Customer", "Comment", "SalesDrone lead ID", "SalesDrone version"),
                        List.of("A & B", "First line\nSecond line", "sample-1", "2"),
                        List.of("=literal", "日本語", "sample-2", "1")));
        tables.put("Comments", List.of(List.of("Lead", "Comment"), List.of("A & B", "“Hello”")));
        var sheets = WorkbookFiles.parse("Report.xlsx", WorkbookFiles.write(tables));
        assertEquals(2, sheets.size());
        assertEquals("Leads", sheets.get(0).name());
        assertEquals(tables.get("Leads"), sheets.get(0).rows());
        assertEquals(tables.get("Comments"), sheets.get(1).rows());
    }

    @Test
    public void csvKeepsQuotedNewlinesEmptyColumnsAndEscapedQuotes() throws Exception {
        assertEquals(
                List.of(
                        List.of("Name", "Comment", "Email"),
                        List.of("River, Co", "A\n\"quoted\" note", "")),
                WorkbookFiles.csv(
                        "\uFEFFName,Comment,Email\r\n"
                            + "\"River, Co\",\"A\n"
                            + "\"\"quoted\"\" note\",\r\n"));
    }

    @Test
    public void xlsxRejectsFormulaCellsBeforePreview() throws Exception {
        byte[] source =
                WorkbookFiles.write(Map.of("Leads", List.of(List.of("Name"), List.of("A"))));
        var bytes = new ByteArrayOutputStream();
        try (var in = new ZipInputStream(new ByteArrayInputStream(source));
                var out = new ZipOutputStream(bytes)) {
            ZipEntry part;
            while ((part = in.getNextEntry()) != null) {
                out.putNextEntry(new ZipEntry(part.getName()));
                var data = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int count;
                while ((count = in.read(buf)) != -1) data.write(buf, 0, count);
                String value = data.toString("UTF-8");
                if (part.getName().equals("xl/worksheets/sheet1.xml"))
                    value = value.replace("</is>", "</is><f>1+1</f>");
                out.write(value.getBytes("UTF-8"));
                out.closeEntry();
            }
        }
        try {
            WorkbookFiles.parse("Formula.xlsx", bytes.toByteArray());
            fail("Expected the formula to be rejected");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("formulas"));
        }
    }
}
