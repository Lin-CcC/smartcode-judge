package org.dromara.scj.stats.support;

import java.util.List;

/**
 * 极简 CSV 生成：带 UTF-8 BOM（Excel 直接双击可正确显示中文），字段内逗号/引号/换行按 RFC4180 转义。
 */
public final class CsvWriter {

    private final StringBuilder body = new StringBuilder();

    public CsvWriter row(List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                body.append(',');
            }
            body.append(escape(cells.get(i)));
        }
        body.append("\r\n");
        return this;
    }

    public byte[] toBytes() {
        return ("\ufeff" + body).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        // 防 CSV 公式注入：以 = + - @ 或制表/回车开头的单元格会被 Excel 当公式执行
        if (!text.isEmpty()) {
            char first = text.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                text = "'" + text;
            }
        }
        boolean needsQuote = text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r");
        String quoted = text.replace("\"", "\"\"");
        return needsQuote ? "\"" + quoted + "\"" : quoted;
    }
}
