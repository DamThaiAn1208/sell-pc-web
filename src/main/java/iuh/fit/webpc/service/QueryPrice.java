package iuh.fit.webpc.service;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Khoảng giá khách viết ngay trong câu tìm: "dưới 15 triệu", "tầm 20tr", "từ 5 đến 10 triệu", "pc 25 triệu".
 * {@code remainingQuery} là phần còn lại sau khi bỏ cụm giá. Dùng chung cho ô tìm kiếm và chat box.
 */
public record QueryPrice(BigDecimal min, BigDecimal max, String remainingQuery) {
    private static final String NUMBER = "(\\d{1,4}(?:[.,]\\d{1,2})?)";
    // Các mẫu chạy trên chữ đã bỏ dấu.
    private static final Pattern RANGE = Pattern.compile(
            "(?:\\btu\\s+)?\\b" + NUMBER + "\\s*(?:(?:trieu|tr|cu)\\s*)?(?:den|toi|-)\\s*" + NUMBER + "\\s*(?:trieu|tr|cu)\\b");
    // Đơn vị nghìn chỉ nhận số từ 2 chữ số và phải có "dưới/tầm...", để "màn hình 2k" không bị coi là giá.
    private static final Pattern BOUND = Pattern.compile(
            "\\b(duoi|toi da|khong qua|tren|hon|tu|tam|khoang|gan)\\s+(?:" + NUMBER + "\\s*(?:trieu|tr|cu)"
                    + "|(\\d{2,4})\\s*(?:k|nghin|ngan))\\b");
    private static final Pattern BARE = Pattern.compile("\\b" + NUMBER + "\\s*(?:trieu|tr)\\b");

    public boolean found() {
        return min != null || max != null;
    }

    public static QueryPrice parse(String query) {
        // Chuẩn NFC để bỏ dấu xong mỗi ký tự vẫn ở đúng vị trí cũ.
        String text = Normalizer.normalize(query, Normalizer.Form.NFC);
        StringBuilder folded = new StringBuilder(VectorSearchService.foldDiacritics(text.toLowerCase(Locale.ROOT)));
        boolean aligned = folded.length() == text.length();
        StringBuilder rest = new StringBuilder(text);
        BigDecimal min = null;
        BigDecimal max = null;

        Matcher range = RANGE.matcher(folded);
        if (range.find()) {
            min = millions(range.group(1));
            max = millions(range.group(2));
            if (min.compareTo(max) > 0) {
                BigDecimal swap = min;
                min = max;
                max = swap;
            }
            blank(folded, rest, aligned, range.start(), range.end());
        } else {
            Matcher bound = BOUND.matcher(folded);
            while (bound.find()) {
                BigDecimal value = bound.group(2) != null ? millions(bound.group(2))
                        : new BigDecimal(bound.group(3)).movePointRight(3);
                switch (bound.group(1)) {
                    case "duoi", "toi da", "khong qua" -> max = value;
                    case "tren", "hon", "tu" -> min = value;
                    default -> {
                        min = around(value, "0.75");
                        max = around(value, "1.15");
                    }
                }
                blank(folded, rest, aligned, bound.start(), bound.end());
            }
            if (min == null && max == null) {
                // Chỉ nêu con số, ví dụ "pc 25 triệu": hiểu là tầm giá đó.
                Matcher bare = BARE.matcher(folded);
                if (bare.find()) {
                    BigDecimal value = millions(bare.group(1));
                    min = around(value, "0.75");
                    max = around(value, "1.15");
                    blank(folded, rest, aligned, bare.start(), bare.end());
                }
            }
            if (min != null && max != null && min.compareTo(max) > 0) min = null;
        }
        return new QueryPrice(min, max, rest.toString().replaceAll("\\s+", " ").trim());
    }

    private static BigDecimal millions(String number) {
        return new BigDecimal(number.replace(',', '.')).movePointRight(6);
    }

    private static BigDecimal around(BigDecimal value, String factor) {
        return value.multiply(new BigDecimal(factor));
    }

    /** Thay cụm giá bằng dấu cách ở cả hai chuỗi, giữ nguyên độ dài để các vị trí sau vẫn đúng. */
    private static void blank(StringBuilder folded, StringBuilder rest, boolean aligned, int start, int end) {
        if (!aligned) return;
        for (int i = start; i < end; i++) {
            folded.setCharAt(i, ' ');
            rest.setCharAt(i, ' ');
        }
    }
}
