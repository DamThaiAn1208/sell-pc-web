package iuh.fit.webpc.service;

import iuh.fit.webpc.config.MoneyFormatter;
import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.exception.NotFoundException;
import iuh.fit.webpc.service.ChatModelClient.Message;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Trợ lý tư vấn: tìm sản phẩm đang bán bằng bộ tìm kiếm của cửa hàng, đưa kết quả cho mô hình
 * rồi gắn lại thẻ sản phẩm theo mã [SPid]. Giá và tồn kho luôn lấy từ database.
 * Không gửi dữ liệu tài khoản hay đơn hàng cho mô hình. Không bọc transaction quanh lời gọi mạng.
 */
@Service
public class ShopChatService {
    private static final int MAX_CONTEXT_PRODUCTS = 10;
    private static final int MAX_CARDS = 4;
    private static final int HISTORY_ENTRIES = 6;

    public record ProductCard(Long id, String name, String price, String imageUrl, boolean inStock) implements Serializable {
    }

    public record Entry(String role, String text, List<ProductCard> products) implements Serializable {
    }

    public record PriceHint(BigDecimal min, BigDecimal max, String remainingQuery) {
    }

    private static final String INSTRUCTIONS = """
            Bạn là trợ lý bán hàng của cửa hàng máy tính PCSPACE.
            - Trả lời bằng tiếng Việt, ngắn gọn (khoảng 120 từ trở xuống), văn bản thường, không dùng Markdown.
            - Giá, thông số và tình trạng hàng chỉ lấy từ DANH SÁCH SẢN PHẨM bên dưới, không tự bịa.
            - Khi giới thiệu sản phẩm, ghi mã dạng [SP12] ngay sau tên, tối đa 3 sản phẩm.
            - Nếu danh sách không có sản phẩm phù hợp, nói rằng chưa tìm thấy và hỏi thêm nhu cầu hoặc ngân sách.
            - Chỉ trả lời về cửa hàng, máy tính và linh kiện. Không hứa giảm giá hay khuyến mãi.
            - Không hỏi số điện thoại, địa chỉ hay mật khẩu. Khách xem đơn hàng ở mục "Đơn hàng của tôi".

            CHÍNH SÁCH
            - Bảo hành theo thời hạn của nhà sản xuất;
            mang sản phẩm và hóa đơn đến cửa hàng hoặc gọi 0123 456 789.
            - Đổi mới trong 7 ngày nếu lỗi do nhà sản xuất, còn đủ hộp và phụ kiện;
            không đổi hàng va đập, vào nước, tự sửa.
            - Miễn phí giao hàng; đơn được xác nhận rồi mới giao. Khách tự hủy được khi đơn còn Chờ duyệt.
            - Thanh toán khi nhận hàng (COD) hoặc chuyển khoản.
            """;

    private static final Pattern PRODUCT_TAG = Pattern.compile("\\[\\s*SP\\s*(\\d{1,12})\\s*]", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("(?<![\\d.,])(?:\\+84|0)(?:[ .-]?\\d){9}(?![\\d])");
    /** Chạy trên chữ đã bỏ dấu: "dưới 15 triệu", "tầm 20tr", "trên 5 củ". */
    private static final Pattern PRICE = Pattern.compile(
            "\\b(duoi|toi da|khong qua|tren|hon|tu|tam|khoang|gan)\\s+(\\d{1,4}(?:[.,]\\d{1,2})?)\\s*(?:trieu|tr|cu)\\b");

    private final CatalogService catalog;
    private final ChatModelClient model;
    private final MoneyFormatter money;

    public ShopChatService(CatalogService catalog, ChatModelClient model, MoneyFormatter money) {
        this.catalog = catalog;
        this.model = model;
        this.money = money;
    }

    /** Trả lời một câu hỏi; {@code history} là các lượt trước trong cùng phiên, cũ nhất đứng đầu. */
    public List<Entry> answer(String rawQuestion, List<Entry> history) {
        String question = mask(rawQuestion.trim());
        List<Entry> recent = history.subList(Math.max(0, history.size() - HISTORY_ENTRIES), history.size());
        Map<Long, Product> context = contextProducts(question, recent);

        List<Message> messages = new ArrayList<>();
        messages.add(new Message("system", systemPrompt(context.values())));
        recent.forEach(e -> messages.add(new Message(e.role(), withTags(e))));
        messages.add(new Message("user", question));

        List<Entry> updated = new ArrayList<>(recent);
        updated.add(new Entry("user", question, List.of()));
        updated.add(toEntry(model.complete(messages), context));
        return updated;
    }

    static String mask(String text) {
        String noEmail = EMAIL.matcher(text).replaceAll("[đã ẩn email]");
        return PHONE.matcher(noEmail).replaceAll("[đã ẩn số điện thoại]");
    }

    public static PriceHint priceHint(String question) {
        // Chuẩn NFC để bỏ dấu xong mỗi ký tự vẫn ở đúng vị trí cũ.
        String text = java.text.Normalizer.normalize(question, java.text.Normalizer.Form.NFC);
        String folded = VectorSearchService.foldDiacritics(text.toLowerCase(Locale.ROOT));
        Matcher m = PRICE.matcher(folded);
        BigDecimal min = null;
        BigDecimal max = null;
        StringBuilder rest = new StringBuilder(text);
        List<int[]> spans = new ArrayList<>();
        while (m.find()) {
            BigDecimal value = new BigDecimal(m.group(2).replace(',', '.')).movePointRight(6);
            switch (m.group(1)) {
                case "duoi", "toi da", "khong qua" -> max = value;
                case "tren", "hon", "tu" -> min = value;
                default -> {
                    min = value.multiply(new BigDecimal("0.75"));
                    max = value.multiply(new BigDecimal("1.15"));
                }
            }
            spans.add(new int[]{m.start(), m.end()});
        }
        if (folded.length() == text.length()) {
            for (int i = spans.size() - 1; i >= 0; i--)
                rest.replace(spans.get(i)[0], spans.get(i)[1], " ");
        }
        if (min != null && max != null && min.compareTo(max) > 0) {
            min = null;
        }
        return new PriceHint(min, max, rest.toString().replaceAll("\\s+", " ").trim());
    }

    /** Sản phẩm vừa giới thiệu (để hỏi tiếp) cộng kết quả tìm cho câu hiện tại. */
    private Map<Long, Product> contextProducts(String question, List<Entry> recent) {
        Map<Long, Product> result = new LinkedHashMap<>();
        if (!recent.isEmpty()) {
            for (ProductCard card : recent.get(recent.size() - 1).products()) {
                try {
                    result.put(card.id(), catalog.product(card.id()));
                } catch (NotFoundException hidden) {
                    // Sản phẩm vừa bị ngừng bán hoặc ẩn: không đưa vào nữa.
                }
            }
        }
        List<Product> found = find(question);
        if (found.isEmpty()) {
            for (int i = recent.size() - 1; i >= 0; i--) {
                if (recent.get(i).role().equals("user")) {
                    found = find(recent.get(i).text());
                    break;
                }
            }
        }
        for (Product p : found) {
            if (result.size() >= MAX_CONTEXT_PRODUCTS)
                break;
            result.putIfAbsent(p.getId(), p);
        }
        return result;
    }

    private List<Product> find(String question) {
        PriceHint price = priceHint(question);
        List<Product> found = search(price.remainingQuery(), price);
        // Câu chung chung như "linh kiện dưới 5 triệu" không khớp sản phẩm nào: vẫn liệt kê theo khoảng giá.
        if (found.isEmpty() && (price.min() != null || price.max() != null))
            found = search(null, price);
        return found;
    }

    private List<Product> search(String query, PriceHint price) {
        // fastMode: dùng vector tại máy cho câu hỏi, không tốn thêm lượt gọi API tạo vector.
        return catalog.searchSemantic(query, null, null, price.min(), price.max(),
                        null, null, null, "semantic", 0, true)
                .page().getContent().stream().limit(MAX_CONTEXT_PRODUCTS).toList();
    }

    private String systemPrompt(Iterable<Product> products) {
        StringBuilder sb = new StringBuilder(INSTRUCTIONS);
        sb.append("\nLOẠI HÀNG ĐANG BÁN: ")
                .append(catalog.categories().stream().map(Category::getName).collect(Collectors.joining(", ")));
        sb.append("\n\nDANH SÁCH SẢN PHẨM\n");
        int count = 0;
        for (Product p : products) {
            count++;
            sb.append("[SP").append(p.getId()).append("] ").append(p.getName())
                    .append(" | loại: ").append(p.getCategory().getName())
                    .append(" | giá: ").append(money.format(p.getPrice()))
                    .append(" | ").append(p.getStock() > 0 ? "còn hàng" : "hết hàng");
            String summary = p.getConfigSummary();
            if (summary != null && !summary.isBlank()) {
                sb.append(" | ").append(summary.length() > 160 ? summary.substring(0, 160) : summary);
            }
            sb.append('\n');
        }
        if (count == 0)
            sb.append("(Không tìm thấy sản phẩm phù hợp với câu hỏi này.)\n");
        return sb.toString();
    }

    private static String withTags(Entry entry) {
        if (entry.products().isEmpty())
            return entry.text();
        return entry.text() + "\nSản phẩm đã giới thiệu: " + entry.products().stream()
                .map(c -> c.name() + " [SP" + c.id() + "]").collect(Collectors.joining("; "));
    }

    /** Chỉ tạo thẻ cho mã nằm trong danh sách đã đưa cho mô hình, rồi bỏ mã khỏi câu trả lời. */
    private Entry toEntry(String answer, Map<Long, Product> context) {
        Set<Long> ids = new LinkedHashSet<>();
        Matcher m = PRODUCT_TAG.matcher(answer);
        while (m.find())
            ids.add(Long.parseLong(m.group(1)));
        List<ProductCard> cards = ids.stream().filter(context::containsKey).limit(MAX_CARDS).map(context::get)
                .map(p -> new ProductCard(p.getId(), p.getName(), money.format(p.getPrice()), p.getImageUrl(), p.getStock() > 0))
                .collect(Collectors.toCollection(ArrayList::new));
        String text = PRODUCT_TAG.matcher(answer).replaceAll("")
                .replace("**", "")
                .replaceAll("[ \\t]+([,.;:!?])", "$1")
                .replaceAll("[ \\t]{2,}", " ")
                .trim();
        return new Entry("assistant", text, cards);
    }
}
