package com.alfred.money;

import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.model.StylesTable;
import org.apache.poi.xssf.usermodel.*;
import org.apache.poi.xssf.usermodel.extensions.XSSFCellFill;
import org.apache.xmlbeans.XmlException;
import org.openxmlformats.schemas.drawingml.x2006.chart.ChartSpaceDocument;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTFill;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STPatternType;

/** 엑셀을 Numbers 가계부처럼 그리는 도구: 칸 모양(글꼴·색·테두리) · 표 · 그래프. 무엇을 그릴지는 {@link ExcelExporter} */
final class ExcelKit {
    /** 원본 글꼴(나눔고딕 굵게). Numbers 는 엑셀을 열 때 나눔고딕의 굵게를 버려서 굵은 글꼴 이름으로 적는다 (Excel 에서도 같은 모양) */
    static final String FONT = "나눔고딕 Bold", WHITE = "FFFFFF", BLACK = "000000";
    static final String YEN = "[$¥-411]#,##0", WON = "[$₩-412]#,##0", PCT = "0.0%", PCT2 = "0.00%", INT = "#,##0", NUM = "#,##0.####", TEXT = "@";

    final XSSFWorkbook wb = new XSSFWorkbook();
    private final DataFormat df = wb.createDataFormat();
    private final Map<Object, XSSFCellStyle> styles = new HashMap<>();
    private final Map<Object, XSSFFont> fonts = new HashMap<>();

    /** 선 하나: 굵기 + 색 */
    record Edge(BorderStyle style, String color) {}
    static final Edge THICK = new Edge(BorderStyle.THICK, BLACK), MEDIUM = new Edge(BorderStyle.MEDIUM, BLACK),
            THIN = new Edge(BorderStyle.THIN, BLACK), HAIR = new Edge(BorderStyle.HAIR, BLACK),
            RED_LINE = new Edge(BorderStyle.THICK, "FF0000"), SOFT = new Edge(BorderStyle.THIN, "A5A5A5");

    /** bg: "RRGGBB" 또는 위→아래 그러데이션 "RRGGBB>RRGGBB" */
    private record Look(int size, String color, String bg, String fmt, HorizontalAlignment align, boolean wrap, Edge l, Edge r, Edge t, Edge b) {}

    static XSSFColor rgb(String h) {
        return new XSSFColor(new byte[] {(byte) 255, (byte) Integer.parseInt(h.substring(0, 2), 16), (byte) Integer.parseInt(h.substring(2, 4), 16),
                (byte) Integer.parseInt(h.substring(4, 6), 16)}, null);
    }

    XSSFFont font(int size, String color) {
        return fonts.computeIfAbsent(size + color, k -> {
            XSSFFont f = wb.createFont();
            f.setBold(true);
            f.setFontHeightInPoints((short) size);
            f.setColor(rgb(color));
            f.setFontName(FONT);
            return f;
        });
    }

    private XSSFCellStyle style(Look k) {
        return styles.computeIfAbsent(k, x -> {
            XSSFCellStyle s = wb.createCellStyle();
            s.setFont(font(k.size, k.color));
            s.setVerticalAlignment(VerticalAlignment.CENTER);
            s.setAlignment(k.align);
            s.setDataFormat(df.getFormat(k.fmt));
            s.setShrinkToFit(!k.wrap);
            s.setWrapText(k.wrap);   // 그래도 길면 잘리지 않고 작아지게
            if (k.bg != null && k.bg.contains(">")) gradient(s, k.bg);
            else if (k.bg != null) {
                s.setFillForegroundColor(rgb(k.bg));
                s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            }
            if (k.l != null) { s.setBorderLeft(k.l.style); s.setLeftBorderColor(rgb(k.l.color)); }
            if (k.r != null) { s.setBorderRight(k.r.style); s.setRightBorderColor(rgb(k.r.color)); }
            if (k.t != null) { s.setBorderTop(k.t.style); s.setTopBorderColor(rgb(k.t.color)); }
            if (k.b != null) { s.setBorderBottom(k.b.style); s.setBottomBorderColor(rgb(k.b.color)); }
            return s;
        });
    }

    /** POI 에 그러데이션 칸 함수가 없어서 XML 로 넣는다 */
    private void gradient(XSSFCellStyle s, String bg) {
        String[] c = bg.split(">");
        try {
            CTFill f = CTFill.Factory.parse("<xml-fragment xmlns:m=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><m:gradientFill degree=\"90\">"
                    + "<m:stop position=\"0\"><m:color rgb=\"FF" + c[0] + "\"/></m:stop><m:stop position=\"1\"><m:color rgb=\"FF" + c[1]
                    + "\"/></m:stop></m:gradientFill></xml-fragment>");
            StylesTable st = wb.getStylesSource();
            // POI 는 그러데이션끼리 다 같다고 보고 첫 색으로 합친다 → 하나뿐인 단색으로 등록한 뒤 내용을 바꾼다
            XSSFCellFill slot = new XSSFCellFill(CTFill.Factory.newInstance(), st.getIndexedColors());
            slot.setPatternType(STPatternType.SOLID);
            slot.setFillForegroundColor(rgb(String.format("%06X", bg.hashCode() & 0xFFFFFF)));
            slot.setFillBackgroundColor(rgb(c[0]));
            s.getCoreXf().setFillId(st.putFill(slot));
            slot.getCTFill().set(f);
            s.getCoreXf().setApplyFill(true);
        } catch (XmlException e) {
            throw new IllegalStateException(e);
        }
    }

    // ───────── 시트 ─────────
    /** widths: 열 너비(pt). Numbers 에서 쓰던 단위 그대로 */
    XSSFSheet sheet(String name, double... widths) {
        XSSFSheet sh = wb.createSheet(name);
        sh.setDisplayGridlines(false);
        sh.setDefaultRowHeightInPoints(30);
        for (int i = 0; i < widths.length; i++) sh.setColumnWidth(i, (int) Math.round((widths[i] * 96 / 72 - 5) / 7 * 256));
        sh.setZoom(75);
        sh.setFitToPage(true);
        sh.getPrintSetup().setLandscape(true);
        sh.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);
        sh.getPrintSetup().setFitWidth((short) 1);
        sh.getPrintSetup().setFitHeight((short) 1);
        return sh;
    }

    /** 표 바깥 칸에 그릴 선: Numbers 는 합친 칸의 왼쪽·아래 선을 첫 칸 만큼만 그려서, 옆 칸에도 같은 선을 준다 */
    private record Halo(XSSFSheet sh, int r, int c, boolean right, Edge e) {}
    private final List<Halo> halos = new ArrayList<>();

    /** 저장하기 바로 전에 한 번 */
    void finish() {
        Map<Object, XSSFCellStyle> made = new HashMap<>();
        for (Halo h : halos) {
            Cell c = row(h.sh, h.r).getCell(h.c, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
            CellStyle old = c.getCellStyle();
            c.setCellStyle(made.computeIfAbsent(List.of(old.getIndex(), h.right, h.e), x -> {
                XSSFCellStyle s = wb.createCellStyle();
                s.cloneStyleFrom(old);
                if (h.right) { s.setBorderRight(h.e.style); s.setRightBorderColor(rgb(h.e.color)); }
                else { s.setBorderTop(h.e.style); s.setTopBorderColor(rgb(h.e.color)); }
                return s;
            }));
        }
        // 빈 줄도 높이를 적어 둬야 그래프가 제자리에 놓인다
        for (Sheet sh : wb) for (int r = 0; r <= sh.getLastRowNum(); r++) row(sh, r);
    }

    static Row row(Sheet sh, int r) {
        Row x = sh.getRow(r);
        if (x == null) { x = sh.createRow(r); x.setHeightInPoints(30); }
        return x;
    }

    static void height(Sheet sh, int r, double pt) { row(sh, r).setHeightInPoints((float) pt); }

    /** 표 밖에 쓰는 제목. r1~r2 줄, c1~c2 칸을 합친다. small 이 있으면 뒤에 작은 글씨로 */
    void title(Sheet sh, int r1, int r2, int c1, int c2, String text, String small, int size, int smallSize, String color, boolean center) {
        XSSFCellStyle s = style(new Look(size, color, null, TEXT, center ? HorizontalAlignment.CENTER : HorizontalAlignment.LEFT, false, null, null, null, null));
        for (int r = r1; r <= r2; r++) row(sh, r);
        Cell c = row(sh, r1).createCell(c1);
        XSSFRichTextString t = new XSSFRichTextString();
        t.append(text, font(size, color));
        if (small != null) t.append(" " + small, font(smallSize, color));
        c.setCellValue(t);
        c.setCellStyle(s);
        if (r2 > r1 || c2 > c1) sh.addMergedRegion(new CellRangeAddress(r1, r2, c1, c2));
    }

    /** 글자가 칸에 들어가는 크기 (원본도 긴 이름은 12·11·10 으로 줄여 씀) */
    static int fit(String s, int max, double width) {
        double em = em(s);
        return em == 0 ? max : Math.max(6, Math.min(max, (int) ((width - 6) / em)));
    }

    /** 글자 폭 어림 (1 = 글자 크기만큼) */
    private static double em(String s) {
        double em = 0;
        for (int cp : s.codePoints().toArray()) em += cp == 0xFE0F ? 0 : cp > 0x1F000 ? 1.25 : cp > 0x1100 ? 0.95 : cp == ' ' ? 0.3 : 0.62;
        return em;
    }

    private static int[] ones(int n) { int[] a = new int[n]; Arrays.fill(a, 1); return a; }

    /** 표 하나: 칸을 채우고 선을 그은 다음 draw() 로 한 번에 그린다 */
    final class Table {
        private final class C { Object v; String small; int size = 15; String color = BLACK, bg, fmt = TEXT; HorizontalAlignment align = HorizontalAlignment.CENTER; boolean wrap; Edge l, r, t, b; }
        final XSSFSheet sh; final int r0, c0, rows, cols;
        private final C[][] g;
        private final List<int[]> merges = new ArrayList<>();

        /** 표의 칸마다 시트에서 시작하는 자리 (칸 하나가 시트 여러 칸을 차지할 수 있음) */
        private final int[] off;

        Table(XSSFSheet sh, int r0, int c0, int rows, int cols) { this(sh, r0, c0, rows, ones(cols)); }

        /** spans: 표의 칸 하나가 시트 몇 칸을 차지하는지. 위아래 표의 양 끝을 맞출 때 씀 */
        Table(XSSFSheet sh, int r0, int c0, int rows, int[] spans) {
            this.sh = sh; this.r0 = r0; this.c0 = c0; this.rows = rows; this.cols = spans.length;
            off = new int[cols + 1];
            for (int i = 0; i < cols; i++) off[i + 1] = off[i] + spans[i];
            g = new C[rows][cols];
            for (C[] x : g) for (int i = 0; i < cols; i++) x[i] = new C();
        }

        Table put(int r, int c, Object v, String fmt, int size) { C x = g[r][c]; x.v = v; x.fmt = fmt; x.size = size; return this; }
        Table put(int r, int c, Object v, String fmt, int size, String color, String bg) { put(r, c, v, fmt, size); g[r][c].color = color; g[r][c].bg = bg; return this; }
        /** 머리줄·분류 칸: 색 바탕에 흰 글씨 (노란 바탕은 검은 글씨라야 읽힌다) */
        Table label(int r, int c, String v, int size, String bg) { return put(r, c, v, TEXT, size, bg.equals("FFD932") ? BLACK : WHITE, bg); }
        Table small(int r, int c, String v) { g[r][c].small = v; return this; }
        /** 긴 글: 왼쪽에 붙이고 줄을 바꿔 가며 다 보이게 (줄 높이도 늘림) */
        Table wrap(int r, int c) { g[r][c].wrap = true; return left(r, c); }
        Table left(int r, int c) { g[r][c].align = HorizontalAlignment.LEFT; return this; }
        Table head(int size, String bg, String... names) { for (int i = 0; i < names.length; i++) label(0, i, names[i], size, bg); return this; }
        Table merge(int r1, int c1, int r2, int c2) { if (r2 > r1 || c2 > c1) merges.add(new int[] {r1, r2, c1, c2}); return this; }

        /** 바깥 테두리 */
        Table box(int r1, int c1, int r2, int c2, Edge e) {
            for (int r = r1; r <= r2; r++) { g[r][c1].l = e; if (c1 > 0) g[r][c1 - 1].r = e; g[r][c2].r = e; if (c2 < cols - 1) g[r][c2 + 1].l = e; }
            for (int c = c1; c <= c2; c++) { g[r1][c].t = e; if (r1 > 0) g[r1 - 1][c].b = e; g[r2][c].b = e; if (r2 < rows - 1) g[r2 + 1][c].t = e; }
            return this;
        }
        Table box(Edge e) { return box(0, 0, rows - 1, cols - 1, e); }
        /** r 줄 아래 가로선 */
        Table under(int r, int c1, int c2, Edge e) { for (int c = c1; c <= c2; c++) { g[r][c].b = e; if (r < rows - 1) g[r + 1][c].t = e; } return this; }
        /** c 칸 왼쪽 세로선 */
        Table before(int c, int r1, int r2, Edge e) { for (int r = r1; r <= r2; r++) { g[r][c].l = e; if (c > 0) g[r][c - 1].r = e; } return this; }
        /** 칸마다 얇은 선 */
        Table cells(Edge e) { for (C[] x : g) for (C c : x) c.l = c.r = c.t = c.b = e; return this; }

        /** 시트 이름까지 붙은 칸 주소 (그래프가 읽는 자리) */
        String ref(int r, int c) { return "'" + sh.getSheetName() + "'!" + new CellReference(r0 + r, c0 + off[c], true, true).formatAsString(); }
        String ref(int r, int c1, int c2) { return ref(r, c1) + ":" + new CellReference(r0 + r, c0 + off[c2], true, true).formatAsString(); }

        int draw() {
            // 합친 칸은 안쪽 칸도 첫 칸 색으로 (프로그램마다 다르게 보이지 않게)
            for (int[] m : merges)
                for (int r = m[0]; r <= m[1]; r++) for (int c = m[2]; c <= m[3]; c++) { g[r][c].bg = g[m[0]][m[2]].bg; g[r][c].color = g[m[0]][m[2]].color; }
            for (int r = 0; r < rows; r++)
                for (int c = 0; c < cols; c++) {
                    C x = g[r][c];
                    Cell cell = row(sh, r0 + r).createCell(c0 + off[c]);
                    double w = 0;
                    int span = c;
                    for (int[] m : merges) if (m[0] == r && m[2] == c) span = m[3];
                    for (int i = off[c]; i < off[span + 1]; i++) w += sh.getColumnWidthInPixels(c0 + i) * 72 / 96;
                    int size = x.v instanceof String s && x.small == null && !x.wrap ? fit(s, x.size, w) : x.size;
                    boolean two = size < 9 && !x.wrap;   // 너무 작아지면 9pt 두 줄로
                    if (two) size = 9;
                    if (x.wrap && x.v instanceof String s) {
                        int lines = (int) Math.ceil(em(s) * size / (w - 10) * 1.08);
                        row(sh, r0 + r).setHeightInPoints(Math.max(30, 10 + lines * size * 1.4f));
                    }
                    boolean num = x.v instanceof Number;
                    int a = off[c], z = off[c + 1] - 1;
                    for (int i = a; i <= z; i++)
                        (i == a ? cell : row(sh, r0 + r).createCell(c0 + i)).setCellStyle(style(new Look(size, x.color, x.bg, num ? x.fmt : TEXT, x.align, x.wrap || two,
                                i == a ? x.l : null, i == z ? x.r : null, x.t, x.b)));
                    int rr = r, cc = c;
                    if (z > a && merges.stream().noneMatch(m -> m[0] <= rr && rr <= m[1] && m[2] <= cc && cc <= m[3])) sh.addMergedRegion(new CellRangeAddress(r0 + r, r0 + r, c0 + a, c0 + z));
                    if (num) cell.setCellValue(((Number) x.v).doubleValue());
                    else if (x.small != null) {
                        XSSFRichTextString t = new XSSFRichTextString();
                        t.append(x.v.toString(), font(size, x.color));
                        t.append(x.small, font(10, BLACK));
                        cell.setCellValue(t);
                    } else if (x.v != null) cell.setCellValue(x.v.toString());
                }
            for (int r = 0; r < rows; r++) if (g[r][0].l != null && c0 > 0) halos.add(new Halo(sh, r0 + r, c0 - 1, true, g[r][0].l));
            for (int c = 0; c < cols; c++) if (g[rows - 1][c].b != null) for (int i = off[c]; i < off[c + 1]; i++) halos.add(new Halo(sh, r0 + rows, c0 + i, false, g[rows - 1][c].b));
            for (int[] m : merges) sh.addMergedRegion(new CellRangeAddress(r0 + m[0], r0 + m[1], c0 + off[m[2]], c0 + off[m[3] + 1] - 1));
            return r0 + rows;
        }
    }

    // ───────── 그래프 ─────────
    /** 파이 한 조각: 이름·값 칸의 주소와 지금 값 */
    record Slice(String nameRef, String name, String valueRef, double value, String color) {}
    /** 막대/선 하나 */
    record Series(String nameRef, String name, String valueRef, double[] values, String fmt, String color, boolean line, String labelColor) {}

    private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
    private static String fill(String c) { return "<a:solidFill><a:srgbClr val=\"" + c + "\"/></a:solidFill>"; }
    private static String rpr(String tag, int size, String color) {
        return "<a:" + tag + " sz=\"" + size * 100 + "\" b=\"1\">" + fill(color) + "<a:latin typeface=\"" + FONT + "\"/><a:ea typeface=\"" + FONT + "\"/></a:" + tag + ">";
    }
    private static String txPr(int size, String color) { return "<c:txPr><a:bodyPr/><a:lstStyle/><a:p><a:pPr>" + rpr("defRPr", size, color) + "</a:pPr><a:endParaRPr lang=\"ko-KR\"/></a:p></c:txPr>"; }
    private static String chartTitle(String t, int size, String color) {
        if (t == null) return "<c:autoTitleDeleted val=\"1\"/>";
        return "<c:title><c:tx><c:rich><a:bodyPr/><a:lstStyle/><a:p><a:pPr>" + rpr("defRPr", size, color) + "</a:pPr><a:r>" + rpr("rPr", size, color).replace("<a:rPr ", "<a:rPr lang=\"ko-KR\" ")
                + "<a:t>" + esc(t) + "</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title><c:autoTitleDeleted val=\"0\"/>";
    }
    private static String strRef(String ref, List<String> v) {
        StringBuilder s = new StringBuilder("<c:strRef><c:f>" + esc(ref) + "</c:f><c:strCache><c:ptCount val=\"" + v.size() + "\"/>");
        for (int i = 0; i < v.size(); i++) s.append("<c:pt idx=\"").append(i).append("\"><c:v>").append(esc(v.get(i))).append("</c:v></c:pt>");
        return s + "</c:strCache></c:strRef>";
    }
    private static String numRef(String ref, String fmt, double[] v) {
        StringBuilder s = new StringBuilder("<c:numRef><c:f>" + esc(ref) + "</c:f><c:numCache><c:formatCode>" + esc(fmt) + "</c:formatCode><c:ptCount val=\"" + v.length + "\"/>");
        for (int i = 0; i < v.length; i++) s.append("<c:pt idx=\"").append(i).append("\"><c:v>").append(v[i]).append("</c:v></c:pt>");
        return s + "</c:numCache></c:numRef>";
    }

    /** 떨어져 있는 칸들은 괄호로 묶은 주소로 */
    private static String union(List<String> refs) { return refs.size() == 1 ? refs.get(0) : "(" + String.join(",", refs) + ")"; }

    private static final String SHOW = "<c:showLegendKey val=\"0\"/><c:showVal val=\"%d\"/><c:showCatName val=\"%d\"/><c:showSerName val=\"0\"/><c:showPercent val=\"%d\"/><c:showBubbleSize val=\"0\"/>";
    private static final String NS = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><c:chartSpace xmlns:c=\"http://schemas.openxmlformats.org/drawingml/2006/chart\""
            + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"><c:date1904 val=\"0\"/><c:roundedCorners val=\"0\"/><c:chart>";
    private static final String END = "<c:plotVisOnly val=\"1\"/><c:dispBlanksAs val=\"gap\"/></c:chart><c:spPr><a:noFill/><a:ln><a:noFill/></a:ln></c:spPr></c:chartSpace>";

    /** 파이: 이름 + % 를 조각 옆(out) 또는 안에. 1% 가 안 되는 조각은 이름을 빼서 겹치지 않게 */
    void pie(XSSFSheet sh, int[] at, String title, int titleSize, String titleColor, List<Slice> all, boolean out, int size, String labelColor) {
        List<Slice> s = all.stream().filter(x -> x.value > 0).toList();   // 0 원·마이너스(꺼내 쓴 저금)는 조각이 될 수 없다
        double sum = s.stream().mapToDouble(x -> Math.abs(x.value)).sum();
        if (sum == 0) return;   // 아직 아무것도 없는 달
        StringBuilder pts = new StringBuilder(), off = new StringBuilder();
        for (int i = 0; i < s.size(); i++) {
            pts.append("<c:dPt><c:idx val=\"").append(i).append("\"/><c:bubble3D val=\"0\"/><c:spPr>").append(fill(s.get(i).color))
                    .append("<a:ln w=\"12700\">").append(fill(WHITE)).append("</a:ln></c:spPr></c:dPt>");
            if (Math.abs(s.get(i).value) / sum < 0.01) off.append("<c:dLbl><c:idx val=\"").append(i).append("\"/><c:delete val=\"1\"/></c:dLbl>");
            else if (out && Math.abs(s.get(i).value) / sum < 0.04)   // 작은 조각은 한 줄로 적어 옆 이름과 덜 겹치게
                off.append("<c:dLbl><c:idx val=\"").append(i).append("\"/><c:numFmt formatCode=\"0%;0%\" sourceLinked=\"0\"/><c:spPr><a:noFill/><a:ln><a:noFill/></a:ln></c:spPr>")
                        .append(txPr(size - 1, labelColor)).append("<c:dLblPos val=\"outEnd\"/>").append(String.format(SHOW, 0, 1, 1)).append("<c:separator> </c:separator></c:dLbl>");
        }
        String plot = "<c:plotArea><c:layout>" + (out ? "<c:manualLayout><c:layoutTarget val=\"inner\"/><c:xMode val=\"edge\"/><c:yMode val=\"edge\"/>"
                + box(sh, at, title != null) + "</c:manualLayout>" : "") + "</c:layout>"
                + "<c:pieChart><c:varyColors val=\"1\"/><c:ser><c:idx val=\"0\"/><c:order val=\"0\"/>" + pts
                + "<c:dLbls>" + off + "<c:numFmt formatCode=\"0%;0%\" sourceLinked=\"0\"/><c:spPr><a:noFill/><a:ln><a:noFill/></a:ln></c:spPr>" + txPr(size, labelColor)
                + "<c:dLblPos val=\"" + (out ? "outEnd" : "ctr") + "\"/>" + String.format(SHOW, 0, 1, 1) + "<c:separator>\n</c:separator><c:showLeaderLines val=\"1\"/></c:dLbls>"
                + "<c:cat>" + strRef(union(s.stream().map(Slice::nameRef).toList()), s.stream().map(Slice::name).toList()) + "</c:cat>"
                + "<c:val>" + numRef(union(s.stream().map(Slice::valueRef).toList()), "General", s.stream().mapToDouble(Slice::value).toArray()) + "</c:val>"
                + "</c:ser><c:firstSliceAng val=\"" + (out ? turn(s, sum) : 0) + "\"/></c:pieChart></c:plotArea>";
        place(sh, at, NS + chartTitle(title, titleSize, titleColor) + plot + END);
    }

    /** 작은 조각들이 왼쪽·오른쪽에 오도록 돌리는 각도. 위·아래에 몰리면 이름이 겹치거나 표까지 올라간다 */
    private static int turn(List<Slice> s, double sum) {
        int best = 0;
        double low = Double.MAX_VALUE;
        for (int a = 0; a < 360; a += 5) {
            double at = a, cost = 0;
            for (Slice x : s) {
                double part = Math.abs(x.value) / sum * 360, c = Math.cos(Math.toRadians(at + part / 2));
                if (part >= 3.6 && part < 29) cost += c * c * c * c;   // 1~8% 조각
                at += part;
            }
            if (cost < low - 1e-9) { low = cost; best = a; }
        }
        return best;
    }

    /** 이름표가 바깥에 나갈 자리를 남기고 동그라미를 가운데에 */
    private static String box(XSSFSheet sh, int[] at, boolean titled) {
        double w = 0, h = 0;
        for (int c = at[1]; c < at[3]; c++) w += sh.getColumnWidthInPixels(c);
        for (int r = at[0]; r < at[2]; r++) h += row(sh, r).getHeightInPoints() * 96 / 72;
        double d = Math.min(w * 0.56, h * (titled ? 0.56 : 0.62)), y = titled ? 0.30 : (1 - d / h) / 2;
        return String.format(Locale.ROOT, "<c:x val=\"%.4f\"/><c:y val=\"%.4f\"/><c:w val=\"%.4f\"/><c:h val=\"%.4f\"/>", (1 - d / w) / 2, y, d / w, d / h);
    }

    /** 달마다 막대(+선) */
    void bars(XSSFSheet sh, int[] at, String title, String titleColor, String catRef, List<String> cats, List<Series> series, int labelSize) {
        StringBuilder bar = new StringBuilder(), line = new StringBuilder();
        String fmt = series.get(0).fmt;
        for (int i = 0; i < series.size(); i++) {
            Series s = series.get(i);
            String ln = "<a:ln w=\"50800\" cap=\"rnd\">" + fill(s.color) + "<a:round/></a:ln>";
            String x = "<c:ser><c:idx val=\"" + i + "\"/><c:order val=\"" + i + "\"/><c:tx>" + strRef(s.nameRef, List.of(s.name)) + "</c:tx>"
                    + (s.line ? "<c:spPr>" + ln + "</c:spPr><c:marker><c:symbol val=\"circle\"/><c:size val=\"10\"/><c:spPr>" + fill(WHITE) + ln.replace("50800", "38100") + "</c:spPr></c:marker>"
                              : "<c:spPr>" + fill(s.color) + "</c:spPr><c:invertIfNegative val=\"0\"/>")
                    + "<c:dLbls><c:numFmt formatCode=\"" + esc(s.fmt) + "\" sourceLinked=\"0\"/><c:spPr>" + (s.line && series.size() > 1 ? fill("FFF6D5") : "<a:noFill/>") + "<a:ln><a:noFill/></a:ln></c:spPr>" + txPr(labelSize, s.labelColor)
                    + "<c:dLblPos val=\"" + (s.line ? "t" : "outEnd") + "\"/>" + String.format(SHOW, 1, 0, 0) + "</c:dLbls>"
                    + "<c:cat>" + strRef(catRef, cats) + "</c:cat><c:val>" + numRef(s.valueRef, s.fmt, s.values) + "</c:val>" + (s.line ? "<c:smooth val=\"0\"/>" : "") + "</c:ser>";
            (s.line ? line : bar).append(x);
        }
        // 막대는 0 부터 (중간부터 그리면 차이가 부풀려 보인다)
        boolean zero = !bar.isEmpty() && series.stream().flatMapToDouble(x -> Arrays.stream(x.values)).allMatch(v -> v >= 0);
        String ax = "<c:axId val=\"1001\"/><c:axId val=\"1002\"/>";
        String dash = "<c:majorGridlines><c:spPr><a:ln w=\"%d\">" + fill("%s") + "<a:prstDash val=\"sysDot\"/></a:ln></c:spPr></c:majorGridlines>";
        String plot = "<c:plotArea><c:layout/>"
                + (bar.isEmpty() ? "" : "<c:barChart><c:barDir val=\"col\"/><c:grouping val=\"clustered\"/><c:varyColors val=\"0\"/>" + bar + "<c:gapWidth val=\"30\"/>" + ax + "</c:barChart>")
                + (line.isEmpty() ? "" : "<c:lineChart><c:grouping val=\"standard\"/><c:varyColors val=\"0\"/>" + line + "<c:marker val=\"1\"/>" + ax + "</c:lineChart>")
                + "<c:catAx><c:axId val=\"1001\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling><c:delete val=\"0\"/><c:axPos val=\"b\"/>" + String.format(dash, 12700, "7F7F7F")
                + "<c:numFmt formatCode=\"General\" sourceLinked=\"0\"/><c:majorTickMark val=\"none\"/><c:minorTickMark val=\"none\"/><c:tickLblPos val=\"low\"/><c:spPr><a:ln w=\"12700\">" + fill(BLACK) + "</a:ln></c:spPr>"
                + txPr(12, BLACK) + "<c:crossAx val=\"1002\"/><c:crosses val=\"autoZero\"/><c:auto val=\"1\"/><c:lblAlgn val=\"ctr\"/><c:lblOffset val=\"100\"/><c:noMultiLvlLbl val=\"1\"/></c:catAx>"
                + "<c:valAx><c:axId val=\"1002\"/><c:scaling><c:orientation val=\"minMax\"/>" + (zero ? "<c:min val=\"0\"/>" : "") + "</c:scaling><c:delete val=\"0\"/><c:axPos val=\"l\"/>" + String.format(dash, 6350, "B8B8B8")
                + "<c:numFmt formatCode=\"" + esc(fmt) + "\" sourceLinked=\"0\"/><c:majorTickMark val=\"none\"/><c:minorTickMark val=\"none\"/><c:tickLblPos val=\"low\"/><c:spPr><a:ln><a:noFill/></a:ln></c:spPr>"
                + txPr(12, BLACK) + "<c:crossAx val=\"1001\"/><c:crosses val=\"autoZero\"/><c:crossBetween val=\"between\"/></c:valAx></c:plotArea>";
        place(sh, at, NS + chartTitle(title, 20, titleColor) + plot + END);
    }

    /** at = {위 줄, 왼쪽 칸, 아래 줄, 오른쪽 칸} */
    private void place(XSSFSheet sh, int[] at, String xml) {
        for (int r = at[0]; r < at[2]; r++) row(sh, r);
        XSSFDrawing d = sh.createDrawingPatriarch();
        XSSFChart chart = d.createChart(d.createAnchor(0, 0, 0, 0, at[1], at[0], at[3], at[2]));
        try {
            chart.getCTChartSpace().set(ChartSpaceDocument.Factory.parse(xml).getChartSpace());
        } catch (XmlException e) {
            throw new IllegalStateException("그래프를 만들지 못했어요", e);
        }
    }
}
