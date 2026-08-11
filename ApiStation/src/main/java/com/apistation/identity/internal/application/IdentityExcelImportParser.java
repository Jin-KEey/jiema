package com.apistation.identity.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.identity.api.IdentityErrorCode;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@Component
public class IdentityExcelImportParser {
    public List<IdentityImportRow> parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new BusinessException(IdentityErrorCode.INVALID_IMPORT);
        try {
            Map<String, byte[]> entries = new HashMap<>();
            try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (!entry.isDirectory()) entries.put(entry.getName(), zip.readAllBytes());
                }
            }
            byte[] sheet = entries.get("xl/worksheets/sheet1.xml");
            if (sheet == null) throw new BusinessException(IdentityErrorCode.INVALID_IMPORT);
            List<String> shared = parseShared(entries.get("xl/sharedStrings.xml"));
            Document document = builder().parse(new ByteArrayInputStream(sheet));
            NodeList rows = document.getElementsByTagName("row");
            if (rows.getLength() < 1) throw new BusinessException(IdentityErrorCode.INVALID_IMPORT);
            Map<String, Integer> columns = new HashMap<>();
            NodeList headerCells = ((Element) rows.item(0)).getElementsByTagName("c");
            for (int i = 0; i < headerCells.getLength(); i++) {
                Element cell = (Element) headerCells.item(i);
                String ref = cell.getAttribute("r");
                String col = ref.replaceAll("[0-9]", "");
                String value = value(cell, shared);
                if (isName(value)) columns.put("name", columnIndex(col));
                if (isId(value)) columns.put("id", columnIndex(col));
            }
            if (!columns.containsKey("name") || !columns.containsKey("id")) throw new BusinessException(IdentityErrorCode.INVALID_IMPORT, "Excel必须包含姓名和身份证号两列");
            List<IdentityImportRow> result = new ArrayList<>();
            for (int rowIndex = 1; rowIndex < rows.getLength(); rowIndex++) {
                Node row = rows.item(rowIndex);
                String name = cellAt((Element) row, columns.get("name"), shared);
                String id = cellAt((Element) row, columns.get("id"), shared);
                if ((name == null || name.isBlank()) && (id == null || id.isBlank())) continue;
                result.add(new IdentityImportRow(rowIndex + 1, name == null ? "" : name.strip(), id == null ? "" : id.strip()));
            }
            return result;
        } catch (BusinessException ex) { throw ex; }
        catch (Exception ex) { throw new BusinessException(IdentityErrorCode.INVALID_IMPORT, "无法读取Excel文件"); }
    }

    private static String cellAt(Element row, int column, List<String> shared) {
        NodeList cells = row.getElementsByTagName("c");
        for (int i = 0; i < cells.getLength(); i++) {
            Element cell = (Element) cells.item(i);
            String ref = cell.getAttribute("r").replaceAll("[0-9]", "");
            if (columnIndex(ref) == column) return value(cell, shared);
        }
        return "";
    }
    private static String value(Element cell, List<String> shared) {
        NodeList textValues = cell.getElementsByTagName("t");
        if (textValues.getLength() > 0) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < textValues.getLength(); i++) text.append(textValues.item(i).getTextContent());
            return text.toString();
        }
        NodeList values = cell.getElementsByTagName("v");
        String raw = values.getLength() == 0 ? "" : values.item(0).getTextContent();
        if ("s".equals(cell.getAttribute("t"))) {
            try { return shared.get(Integer.parseInt(raw)); } catch (Exception ignored) { return ""; }
        }
        return raw;
    }
    private static List<String> parseShared(byte[] data) throws Exception {
        List<String> result = new ArrayList<>();
        if (data == null) return result;
        Document doc = builder().parse(new ByteArrayInputStream(data));
        NodeList nodes = doc.getElementsByTagName("si");
        for (int i = 0; i < nodes.getLength(); i++) result.add(nodes.item(i).getTextContent());
        return result;
    }
    private static DocumentBuilderFactory factory() { return null; }
    private static javax.xml.parsers.DocumentBuilder builder() throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        f.setNamespaceAware(false);
        return f.newDocumentBuilder();
    }
    private static String header(String s) { return s == null ? "" : s.replace("\uFEFF", "").replace('\u00A0', ' ').strip(); }
    private static boolean isName(String s) { String value = header(s); return value.equalsIgnoreCase("姓名") || value.equalsIgnoreCase("name"); }
    private static boolean isId(String s) { String value = header(s).toLowerCase(java.util.Locale.ROOT); return List.of("身份证", "身份证号", "身份证号码", "idcard", "id_number").contains(value); }
    private static int columnIndex(String col) { int n = 0; for (char c : col.toUpperCase().toCharArray()) n = n * 26 + c - 'A' + 1; return n; }
}
