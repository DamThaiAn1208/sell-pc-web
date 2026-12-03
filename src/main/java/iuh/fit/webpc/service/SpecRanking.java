package iuh.fit.webpc.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chọn ô "hơn" trong bảng so sánh. Chỉ xếp hạng số đo có chiều tốt/xấu rõ ràng; công suất tiêu thụ,
 * kích thước, tên chip... không xếp hạng. Một thước đo chỉ được đánh dấu khi đọc được ít nhất 2 giá trị khác nhau.
 */
final class SpecRanking {
    private SpecRanking() {
    }

    /** reader trả null khi không đọc được giá trị. */
    private record Metric(String badge, boolean lowerWins, Function<String, Double> reader) {
    }

    private static final String NUMBER = "([0-9]+(?:[.,][0-9]+)*)";

    private static Metric higher(String badge, Function<String, Double> reader) {
        return new Metric(badge, false, reader);
    }

    private static Metric lower(String badge, Function<String, Double> reader) {
        return new Metric(badge, true, reader);
    }

    private static final Map<String, Metric> SIMPLE = Map.ofEntries(
            Map.entry("cores", higher("Nhiều nhân hơn", first(NUMBER))),
            Map.entry("threads", higher("Nhiều luồng hơn", first(NUMBER))),
            Map.entry("base_clock", higher("Xung cao hơn", first(NUMBER + "\\s*(GHz|MHz)"))),
            Map.entry("boost_clock", higher("Xung cao hơn", first(NUMBER + "\\s*(GHz|MHz)"))),
            Map.entry("cache", higher("Đệm lớn hơn", SpecRanking::totalMegabytes)),
            Map.entry("vram", higher("Nhiều VRAM hơn", SpecRanking::gigabytes)),
            Map.entry("memory_bus", higher("Bus rộng hơn", first(NUMBER + "\\s*-?\\s*bit"))),
            Map.entry("shader_count", higher("Nhiều nhân hơn", first(NUMBER))),
            Map.entry("memory_speed", higher("Nhanh hơn", largest(NUMBER + "\\+?\\s*(?:MT/s|Gbps|MHz)"))),
            Map.entry("bus", higher("Nhanh hơn", largest(NUMBER + "\\s*(?:MT/s|MHz)"))),
            Map.entry("latency", lower("Độ trễ thấp hơn", first("CL\\s*" + NUMBER))),
            Map.entry("capacity", higher("Dung lượng lớn hơn", SpecRanking::gigabytes)),
            Map.entry("max_memory", higher("Nâng cấp được nhiều hơn", SpecRanking::gigabytes)),
            Map.entry("ram_slots", higher("Nhiều khe hơn", first(NUMBER))),
            Map.entry("m2_slots", higher("Nhiều khe hơn", first("^\\s*" + NUMBER + "\\s*×"))),
            Map.entry("sata_ports", higher("Nhiều cổng hơn", first("^\\s*" + NUMBER + "\\s*×"))),
            Map.entry("read_speed", higher("Đọc nhanh hơn", first(NUMBER + "\\s*MB/s"))),
            Map.entry("write_speed", higher("Ghi nhanh hơn", first(NUMBER + "\\s*MB/s"))),
            Map.entry("tbw", higher("Bền hơn", first(NUMBER + "\\s*TBW"))),
            Map.entry("rpm", higher("Quay nhanh hơn", first(NUMBER + "\\s*RPM"))),
            Map.entry("warranty", higher("Bảo hành lâu hơn", first(NUMBER + "\\s*năm"))),
            Map.entry("refresh_rate", higher("Mượt hơn", largest(NUMBER + "\\s*Hz"))),
            Map.entry("response_time", lower("Phản hồi nhanh hơn", smallest(NUMBER + "\\s*ms"))),
            Map.entry("brightness", higher("Sáng hơn", first(NUMBER + "\\s*cd"))),
            Map.entry("contrast", higher("Tương phản cao hơn", first(NUMBER + "\\s*:\\s*1"))),
            Map.entry("resolution", higher("Nét hơn", SpecRanking::pixels)),
            Map.entry("frame_rate", higher("Mượt hơn", largest(NUMBER + "\\s*(?:fps|Hz)"))),
            Map.entry("dpi", higher("DPI cao hơn", largest(NUMBER))),
            Map.entry("wattage", higher("Công suất lớn hơn", first(NUMBER + "\\s*W"))),
            Map.entry("airflow", higher("Gió mạnh hơn", largest(NUMBER))),
            Map.entry("static_pressure", higher("Áp suất cao hơn", first(NUMBER))),
            Map.entry("noise", lower("Êm hơn", largest(NUMBER + "\\s*dB"))),
            Map.entry("gpu_clearance", higher("Chứa VGA dài hơn", first(NUMBER + "\\s*mm"))),
            Map.entry("cooler_clearance", higher("Chứa tản cao hơn", first(NUMBER + "\\s*mm"))),
            Map.entry("psu_clearance", higher("Chứa nguồn dài hơn", first(NUMBER + "\\s*mm"))));

    /** Laptop và PC ghi nhiều số đo trong một chuỗi, nên so từng số đo một. */
    private static final Map<String, List<Metric>> COMPOSITE = Map.of(
            "cpu", List.of(
                    higher("Nhiều nhân hơn", first(NUMBER + "\\s*nhân")),
                    higher("Nhiều luồng hơn", first(NUMBER + "\\s*luồng")),
                    higher("Xung tối đa cao hơn", largest(NUMBER + "\\s*GHz")),
                    higher("Đệm lớn hơn", first(NUMBER + "\\s*MB"))),
            "ram", List.of(
                    higher("Dung lượng lớn hơn", SpecRanking::gigabytes),
                    higher("Nhanh hơn", first(NUMBER + "\\s*(?:MHz|MT/s)")),
                    higher("Nâng cấp được nhiều hơn", first("tối đa\\s*" + NUMBER + "\\s*GB"))),
            "storage", List.of(higher("Dung lượng lớn hơn", SpecRanking::gigabytes)),
            "gpu", List.of(
                    higher("Card đồ họa rời", SpecRanking::dedicatedGraphics),
                    higher("Nhiều VRAM hơn", value -> Objects.equals(dedicatedGraphics(value), 1d) ? gigabytes(value) : null)));

    /** Với mỗi sản phẩm, trả về các nhãn mà sản phẩm đó hơn ở thông số này. */
    static List<List<String>> badges(String code, List<String> values) {
        List<List<String>> result = new ArrayList<>(values.size());
        values.forEach(value -> result.add(new ArrayList<>()));
        List<Metric> composite = COMPOSITE.get(code);
        if (composite != null)
            composite.forEach(metric -> mark(metric, values, false, result));
        else if (SIMPLE.containsKey(code))
            mark(SIMPLE.get(code), values, true, result);
        return result;
    }

    // strict: thông số đơn mà có một giá trị không đọc được (vd. "trọn đời") thì không kết luận.
    private static void mark(Metric metric, List<String> values, boolean strict, List<List<String>> result) {
        List<Double> numbers = values.stream().map(value -> value == null ? null : metric.reader().apply(value)).toList();
        if (strict) {
            for (int i = 0; i < values.size(); i++) {
                if (values.get(i) != null && numbers.get(i) == null)
                    return;
            }
        }
        var known = numbers.stream().filter(Objects::nonNull).mapToDouble(Double::doubleValue).summaryStatistics();
        if (known.getCount() < 2 || known.getMin() == known.getMax())
            return;
        double best = metric.lowerWins() ? known.getMin() : known.getMax();
        for (int i = 0; i < numbers.size(); i++) {
            if (numbers.get(i) != null && numbers.get(i) == best)
                result.get(i).add(metric.badge());
        }
    }

    private static Pattern pattern(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static List<Double> all(Pattern pattern, String value) {
        List<Double> found = new ArrayList<>();
        Matcher match = pattern.matcher(value);
        while (match.find()) {
            String unit = match.group().toLowerCase(Locale.ROOT);
            found.add(number(match.group(1), unit.endsWith("ghz")));
        }
        return found;
    }

    private static Function<String, Double> first(String regex) {
        Pattern pattern = pattern(regex);
        return value -> all(pattern, value).stream().findFirst().map(found -> inMegahertz(pattern, value, found)).orElse(null);
    }

    private static Function<String, Double> largest(String regex) {
        Pattern pattern = pattern(regex);
        return value -> all(pattern, value).stream().max(Double::compare).orElse(null);
    }

    private static Function<String, Double> smallest(String regex) {
        Pattern pattern = pattern(regex);
        return value -> all(pattern, value).stream().min(Double::compare).orElse(null);
    }

    // Xung nhịp có thể ghi GHz ở sản phẩm này và MHz ở sản phẩm khác.
    private static double inMegahertz(Pattern pattern, String value, double found) {
        Matcher match = pattern.matcher(value);
        return match.find() && match.group().toLowerCase(Locale.ROOT).endsWith("ghz") ? found * 1000 : found;
    }

    /** "7.150" và "1.024" là hàng nghìn, "38,5" là số lẻ; riêng GHz dùng dấu chấm làm số lẻ. */
    private static double number(String text, boolean gigahertz) {
        if (!gigahertz && text.matches("[0-9]{1,3}(\\.[0-9]{3})+(,[0-9]+)?"))
            text = text.replace(".", "");
        return Double.parseDouble(text.replace(',', '.'));
    }

    private static final Pattern CAPACITY = pattern("(?:([0-9]+)\\s*[x×]\\s*)?" + NUMBER + "\\s*(TB|GB)(?!/|ps)");

    /** Dung lượng đầu tiên trong chuỗi, quy ra GB; "2 x 8GB" là 16. */
    private static Double gigabytes(String value) {
        Matcher match = CAPACITY.matcher(value);
        if (!match.find())
            return null;
        double count = match.group(1) == null ? 1 : Double.parseDouble(match.group(1));
        return count * number(match.group(2), false) * (match.group(3).equalsIgnoreCase("TB") ? 1024 : 1);
    }

    private static final Pattern MEGABYTES = pattern(NUMBER + "\\s*MB");

    private static Double totalMegabytes(String value) {
        List<Double> found = all(MEGABYTES, value);
        return found.isEmpty() ? null : found.stream().mapToDouble(Double::doubleValue).sum();
    }

    private static final Pattern PIXELS = pattern("([0-9]{3,5})\\s*[x×]\\s*([0-9]{3,5})");

    private static Double pixels(String value) {
        Matcher match = PIXELS.matcher(value);
        return match.find() ? Double.parseDouble(match.group(1)) * Double.parseDouble(match.group(2)) : null;
    }

    // "RX Vega" là đồ họa tích hợp trong CPU, không tính là card rời.
    private static final Pattern DEDICATED = pattern("RTX|GTX|Radeon\\W*(?:™\\s*)?RX(?!\\s*Vega)|Arc\\W*(?:™\\s*)?[AB][0-9]{3}");
    private static final Pattern INTEGRATED = pattern("Graphics|UHD|Iris|Adreno|Radeon");

    private static Double dedicatedGraphics(String value) {
        if (DEDICATED.matcher(value).find())
            return 1d;
        return INTEGRATED.matcher(value).find() ? 0d : null;
    }
}
