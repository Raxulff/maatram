package org.maatram.service;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Builds tidy .xlsx downloads: a bold title, a "Generated" line, a gold header row with borders, frozen panes under
 * the header, an autofilter and column widths that fit the content. Dates are written as real Excel dates (IST),
 * numbers as numbers. Text that starts with = + - @ is stored as plain quoted text, so it can never run as a formula.
 */
public final class Excel implements AutoCloseable {
    public static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final DateTimeFormatter GENERATED = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH);

    /** A time of day only: written as "HH:mm". */
    public record Time(Instant at) {}

    private final XSSFWorkbook wb = new XSSFWorkbook();
    private final CellStyle title, sub, header, text, quoted, number, decimal, dateTime, date, time, label;

    public Excel() {
        DataFormat df = wb.createDataFormat();
        Font bold = wb.createFont(); bold.setBold(true);
        Font big = wb.createFont(); big.setBold(true); big.setFontHeightInPoints((short) 14);
        Font grey = wb.createFont(); grey.setItalic(true); grey.setColor(IndexedColors.GREY_50_PERCENT.getIndex());
        title = wb.createCellStyle(); title.setFont(big);
        sub = wb.createCellStyle(); sub.setFont(grey);
        label = wb.createCellStyle(); label.setFont(bold);
        XSSFCellStyle h = wb.createCellStyle();
        h.setFont(bold);
        h.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0xFF, (byte) 0xD4, (byte) 0x5A}, null));
        h.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        h.setVerticalAlignment(VerticalAlignment.CENTER);
        h.setWrapText(true);
        border(h);
        header = h;
        text = bordered(null);
        quoted = bordered(null); quoted.setQuotePrefixed(true);
        number = bordered(df.getFormat("0"));
        decimal = bordered(df.getFormat("0.0"));
        dateTime = bordered(df.getFormat("dd MMM yyyy HH:mm"));
        date = bordered(df.getFormat("dd MMM yyyy"));
        time = bordered(df.getFormat("HH:mm"));
    }
    private static void border(CellStyle s) {
        s.setBorderTop(BorderStyle.THIN); s.setBorderBottom(BorderStyle.THIN); s.setBorderLeft(BorderStyle.THIN); s.setBorderRight(BorderStyle.THIN);
    }
    private CellStyle bordered(Short format) {
        CellStyle s = wb.createCellStyle(); border(s);
        if (format != null) s.setDataFormat(format);
        s.setVerticalAlignment(VerticalAlignment.TOP);
        return s;
    }

    /** One sheet with a title, a "Generated" line and a header row. Add rows, then it is finished when the workbook is written. */
    public final class Table {
        private final Sheet sheet;
        private final int headerRow, cols;
        private int next;
        private final int[] widths;
        private Table(String name, String heading, List<String> headers) {
            sheet = wb.createSheet(safeName(name));
            cols = headers.size(); widths = new int[Math.max(cols, 2)];
            Row t = sheet.createRow(0); Cell tc = t.createCell(0); tc.setCellValue(heading); tc.setCellStyle(title);
            t.setHeightInPoints(22);
            Row g = sheet.createRow(1); Cell gc = g.createCell(0);
            gc.setCellValue("Generated " + GENERATED.format(LocalDateTime.now(Ist.ZONE)) + " IST"); gc.setCellStyle(sub);
            headerRow = 3;
            Row hr = sheet.createRow(headerRow); hr.setHeightInPoints(20);
            for (int i = 0; i < cols; i++) {
                Cell c = hr.createCell(i); c.setCellValue(headers.get(i)); c.setCellStyle(header);
                widths[i] = Math.max(widths[i], headers.get(i).length() + 2);
            }
            next = headerRow + 1;
        }
        public Table row(Object... values) {
            Row r = sheet.createRow(next++);
            for (int i = 0; i < values.length; i++) put(r.createCell(i), values[i], i);
            return this;
        }
        private void put(Cell c, Object v, int col) {
            int w;
            if (v == null) { c.setCellStyle(text); w = 0; }
            else if (v instanceof Number n) {
                boolean whole = n instanceof Integer || n instanceof Long || n instanceof Short;
                c.setCellValue(n.doubleValue()); c.setCellStyle(whole ? number : decimal); w = n.toString().length();
            } else if (v instanceof Time t) {
                if (t.at() == null) { c.setCellStyle(text); w = 0; }
                else { c.setCellValue(LocalDateTime.ofInstant(t.at(), Ist.ZONE)); c.setCellStyle(time); w = 6; }
            } else if (v instanceof Instant i) { c.setCellValue(LocalDateTime.ofInstant(i, Ist.ZONE)); c.setCellStyle(dateTime); w = 18; }
            else if (v instanceof LocalDate d) { c.setCellValue(d); c.setCellStyle(date); w = 12; }
            else if (v instanceof Boolean b) { c.setCellValue(b ? "Yes" : "No"); c.setCellStyle(text); w = 3; }
            else {
                String s = v.toString();
                c.setCellValue(s);
                c.setCellStyle(!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 ? quoted : text);
                w = s.length();
            }
            if (col < widths.length) widths[col] = Math.max(widths[col], w + 2);
        }
        private void finish() {
            int last = Math.max(next - 1, headerRow);
            if (cols > 0) sheet.setAutoFilter(new CellRangeAddress(headerRow, last, 0, cols - 1));
            sheet.createFreezePane(0, headerRow + 1);
            for (int i = 0; i < cols; i++) sheet.setColumnWidth(i, Math.min(60, Math.max(8, widths[i])) * 256);
        }
    }

    /** A two-column "label: value" sheet (e.g. an event summary). */
    public final class Pairs {
        private final Sheet sheet;
        private int next = 3;
        private int w0 = 12, w1 = 12;
        private Pairs(String name, String heading) {
            sheet = wb.createSheet(safeName(name));
            Row t = sheet.createRow(0); Cell tc = t.createCell(0); tc.setCellValue(heading); tc.setCellStyle(title);
            Row g = sheet.createRow(1); Cell gc = g.createCell(0);
            gc.setCellValue("Generated " + GENERATED.format(LocalDateTime.now(Ist.ZONE)) + " IST"); gc.setCellStyle(sub);
        }
        public Pairs add(String k, Object v) {
            Row r = sheet.createRow(next++);
            Cell a = r.createCell(0); a.setCellValue(k); a.setCellStyle(label);
            Cell b = r.createCell(1);
            if (v instanceof Number n) { b.setCellValue(n.doubleValue()); b.setCellStyle(n instanceof Double || n instanceof Float ? decimal : number); }
            else if (v instanceof Instant i) { b.setCellValue(LocalDateTime.ofInstant(i, Ist.ZONE)); b.setCellStyle(dateTime); }
            else { String s = v == null ? "" : v.toString(); b.setCellValue(s); b.setCellStyle(!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0 ? quoted : text); w1 = Math.max(w1, s.length() + 2); }
            w0 = Math.max(w0, k.length() + 2);
            return this;
        }
        public Pairs gap() { next++; return this; }
        private void finish() { sheet.setColumnWidth(0, Math.min(60, w0) * 256); sheet.setColumnWidth(1, Math.min(80, Math.max(20, w1)) * 256); }
    }

    private final List<Table> tables = new ArrayList<>();
    private final List<Pairs> pairs = new ArrayList<>();
    public Table table(String sheetName, String heading, String... headers) { Table t = new Table(sheetName, heading, List.of(headers)); tables.add(t); return t; }
    public Pairs pairs(String sheetName, String heading) { Pairs p = new Pairs(sheetName, heading); pairs.add(p); return p; }

    private static String safeName(String n) {
        String s = n.replaceAll("[\\\\/?*\\[\\]:]", " ").trim();
        return s.isEmpty() ? "Sheet" : s.length() > 31 ? s.substring(0, 31) : s;
    }

    public byte[] bytes() {
        tables.forEach(Table::finish); pairs.forEach(Pairs::finish);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) { wb.write(out); return out.toByteArray(); }
        catch (IOException ex) { throw new IllegalStateException("Could not build the spreadsheet", ex); }
    }

    /** The finished workbook as a download. */
    public ResponseEntity<byte[]> download(String filename) {
        byte[] body = bytes();
        close();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(XLSX).body(body);
    }

    /** A filename-safe slug of a title, e.g. "Palm seed drive" -> "palm-seed-drive". */
    public static String slug(String v) {
        String s = v == null ? "" : v.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        return s.isEmpty() ? "volunteering" : s.length() > 40 ? s.substring(0, 40) : s;
    }

    @Override public void close() { try { wb.close(); } catch (IOException ignored) { } }
}
