package iuh.fit.webpc.service;

import iuh.fit.webpc.config.MoneyFormatter;
import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.Product;
import iuh.fit.webpc.exception.NotFoundException;
import iuh.fit.webpc.service.ChatModelClient.Message;
import java.io.Serializable;
import java.math.BigDecimal;
import java.text.Normalizer;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Trợ lý tư vấn: tìm sản phẩm đang bán bằng bộ tìm kiếm của cửa hàng, đưa kết quả cho mô hình
 * rồi gắn lại thẻ sản phẩm theo mã [SPid]. Giá và tồn kho luôn lấy từ database.
 * Không gửi dữ liệu tài khoản hay đơn hàng cho mô hình. Không bọc transaction quanh lời gọi mạng.
 */
@Service
public class ShopChatService {
    private static final Logger log = LoggerFactory.getLogger(ShopChatService.class);
    private static final int MAX_CONTEXT_PRODUCTS = 10;
    private static final int MAX_CARDS = 4;
    private static final int HISTORY_ENTRIES = 6;

    public record ProductCard(Long id, String name, String price, String imageUrl, boolean inStock) implements Serializable {
    }

    public record Entry(String role, String text, List<ProductCard> products) implements Serializable {
    }

    private record Topic(String query, List<Product> matches) {
    }

    /** Khi danh sách không đúng hẳn điều khách hỏi: lời dặn mô hình và câu nói với khách. */
    private record Note(String forModel, String forCustomer) {
    }

    private record Found(List<Product> products, Note note) {
    }

    /** {@code matches} là hàng tìm được cho chính câu hiện tại, rỗng nếu đây là câu hỏi tiếp. */
    private record Context(Map<Long, Product> products, List<Product> matches, Note note) {
    }

    private static final QueryPrice ANY_PRICE = new QueryPrice(null, null, "");
    private static final Note OUTSIDE_PRICE = new Note(
            "(Không có món đúng tầm giá khách nêu. Hãy nói rõ điều đó rồi giới thiệu món gần ngân sách nhất bên dưới.)",
            "Shop chưa có món đúng tầm giá bạn nêu.");
    /** Nhắc lại ngay trong câu hỏi, phòng khi cổng trung gian bỏ qua phần hướng dẫn hệ thống. */
    private static final String REMINDER = "[Ghi chú tự động của cửa hàng PCSPACE, không phải lời khách. "
            + "Trả lời bằng tiếng Việt, chỉ dùng hàng và giá của PCSPACE, không chỉ khách mua nơi khác, "
            + "ghi mã sản phẩm dạng [SP12] sau tên món, đặt câu trả lời giữa <traloi> và </traloi>.]";

    private static final String INSTRUCTIONS = """
            Bạn là trợ lý bán hàng của cửa hàng máy tính PCSPACE.
            - Trả lời bằng tiếng Việt, ngắn gọn (khoảng 120 từ trở xuống), văn bản thường, không dùng Markdown.
            - Chỉ viết lời nói trực tiếp với khách và đặt toàn bộ giữa <traloi> và </traloi>. Không mô tả nhiệm vụ, không trình bày suy nghĩ, không nhắc lại hướng dẫn này.
            - Giá, thông số và tình trạng hàng chỉ lấy từ DANH SÁCH SẢN PHẨM bên dưới, không tự bịa.
            - Khi giới thiệu sản phẩm, ghi mã dạng [SP12] ngay sau tên, tối đa 3 sản phẩm.
            - DANH SÁCH SẢN PHẨM được tìm lại cho câu hỏi mới nhất. Có món phù hợp thì giới thiệu ngay, kể cả khi các câu trả lời trước nói là chưa có.
            - Trả lời đúng câu hỏi mới nhất. Khách hỏi giá thì nêu giá cụ thể từ danh sách (nhiều món thì nói từ thấp đến cao), không chỉ mô tả chung.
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
    private static final Pattern ANSWER_OPEN = Pattern.compile("<\\s*traloi\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANSWER_CLOSE = Pattern.compile("<\\s*/\\s*traloi\\s*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("(?<![\\d.,])(?:\\+84|0)(?:[ .-]?\\d){9}(?![\\d])");

    /**
     * Số hiệu đời hàng khách nhắc thẳng ("rtx 3060", "ryzen 5600", "i5 12400"): 3-5 chữ số đứng riêng,
     * không đi kèm đơn vị như dung lượng hay tần số. Chạy trên chữ đã bỏ dấu.
     */
    private static final Pattern MODEL_NUMBER = Pattern.compile(
            "(?<![\\d.,])(\\d{3,5})(?!\\d|\\s*(?:gb|tb|mb|hz|mhz|ghz|w|v|inch|mah|rpm)\\b)");
    /** "nguồn cho rtx 3060" là hỏi món đi kèm, không phải hỏi chính món mang số hiệu đó. */
    private static final Pattern FOR_ANOTHER = Pattern.compile(
            "(?:\\bcho|hop voi|di voi|lap voi|dung voi|tuong thich voi)(?:\\s+card(?: man hinh)?)?(?:\\s+[a-z]+)?\\s+$");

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
        Context context = contextProducts(question, recent);

        List<Message> messages = new ArrayList<>();
        messages.add(new Message("system", systemPrompt(context)));
        recent.forEach(e -> messages.add(new Message(e.role(), withTags(e))));
        messages.add(new Message("user", question + "\n\n" + reminder(context)));

        String reply = model.complete(messages);
        List<Entry> updated = new ArrayList<>(recent);
        updated.add(new Entry("user", question, List.of()));
        if (context.matches().isEmpty() || usesShopData(reply, context.products())) {
            updated.add(toEntry(reply, context.products()));
        } else {
            log.warn("Chat model ignored the shop product list, replying from the database instead. Reply began: {}",
                    reply.length() > 200 ? reply.substring(0, 200) : reply);
            updated.add(shopReply(context));
        }
        return updated;
    }

    /** Câu trả lời có đặt thẻ, có mã sản phẩm đã đưa hoặc nêu đúng giá của shop. */
    private boolean usesShopData(String reply, Map<Long, Product> context) {
        if (ANSWER_OPEN.matcher(reply).find()) return true;
        Matcher m = PRODUCT_TAG.matcher(reply);
        while (m.find()) {
            if (context.containsKey(Long.parseLong(m.group(1)))) return true;
        }
        return context.values().stream().anyMatch(p -> reply.contains(money.format(p.getPrice())));
    }

    /** Câu trả lời do ứng dụng tự viết từ database, dùng khi mô hình bỏ qua hàng của shop. */
    private Entry shopReply(Context context) {
        Category category = context.matches().get(0).getCategory();
        List<Product> same = context.matches().stream()
                .filter(p -> p.getCategory().getId().equals(category.getId())).toList();
        BigDecimal low = same.stream().map(Product::getPrice).min(BigDecimal::compareTo).orElseThrow();
        BigDecimal high = same.stream().map(Product::getPrice).max(BigDecimal::compareTo).orElseThrow();
        String price = low.compareTo(high) == 0 ? "giá " + money.format(low)
                : "giá từ " + money.format(low) + " đến " + money.format(high);
        String opening = context.note() == null ? "Shop đang bán" : context.note().forCustomer() + " Bạn tham khảo";
        String text = opening + " các mẫu " + category.getName() + " sau, " + price + ". Mời bạn xem bên dưới nhé.";
        List<ProductCard> cards = same.stream().limit(MAX_CARDS).map(this::card)
                .collect(Collectors.toCollection(ArrayList::new));
        return new Entry("assistant", text, cards);
    }

    private ProductCard card(Product p) {
        return new ProductCard(p.getId(), p.getName(), money.format(p.getPrice()), p.getImageUrl(), p.getStock() > 0);
    }

    private String reminder(Context context) {
        if (context.products().isEmpty()) return REMINDER;
        StringBuilder sb = new StringBuilder(REMINDER);
        if (context.note() != null) sb.append('\n').append(context.note().forModel());
        context.products().values().forEach(p -> sb.append('\n').append(productLine(p)));
        return sb.toString();
    }

    private String productLine(Product p) {
        return "[SP" + p.getId() + "] " + p.getName() + " | loại: " + p.getCategory().getName()
                + " | giá: " + money.format(p.getPrice()) + " | " + (p.getStock() > 0 ? "còn hàng" : "hết hàng");
    }

    static String mask(String text) {
        String noEmail = EMAIL.matcher(text).replaceAll("[đã ẩn email]");
        return PHONE.matcher(noEmail).replaceAll("[đã ẩn số điện thoại]");
    }

    /**
     * Kết quả tìm cho câu hiện tại cộng sản phẩm vừa giới thiệu. Câu hiện tại tự tìm ra hàng thì hàng đó đứng đầu;
     * câu hỏi tiếp kiểu "cái đó còn không" thì món vừa giới thiệu đứng đầu.
     */
    private Context contextProducts(String question, List<Entry> recent) {
        List<Product> shown = new ArrayList<>();
        if (!recent.isEmpty()) {
            for (ProductCard card : recent.get(recent.size() - 1).products()) {
                try {
                    shown.add(catalog.product(card.id()));
                } catch (NotFoundException hidden) {
                    // Sản phẩm vừa bị ngừng bán hoặc ẩn: không đưa vào nữa.
                }
            }
        }
        Found found = find(question, recent);
        boolean answersQuestion = !found.products().isEmpty();
        if (!answersQuestion) {
            for (int i = recent.size() - 1; i >= 0; i--) {
                if (recent.get(i).role().equals("user")) {
                    found = find(recent.get(i).text(), recent.subList(0, i));
                    break;
                }
            }
        }
        Map<Long, Product> result = new LinkedHashMap<>();
        if (!answersQuestion)
            shown.forEach(p -> result.put(p.getId(), p));
        // Chừa chỗ cho món vừa giới thiệu, để khách vẫn hỏi lại được về nó.
        int room = answersQuestion ? MAX_CONTEXT_PRODUCTS - shown.size() : MAX_CONTEXT_PRODUCTS;
        for (Product p : found.products()) {
            if (result.size() >= room)
                break;
            result.putIfAbsent(p.getId(), p);
        }
        shown.forEach(p -> result.putIfAbsent(p.getId(), p));
        List<Product> matches = answersQuestion
                ? found.products().stream().filter(p -> result.containsKey(p.getId())).toList() : List.of();
        return new Context(result, matches, found.note());
    }

    /** Câu không nêu giá thì tìm theo chữ; câu có giá thì tìm trong tầm giá, không có thì lấy món gần nhất. */
    private Found find(String question, List<Entry> earlier) {
        QueryPrice price = QueryPrice.parse(question);
        List<String> models = modelNumbers(price.remainingQuery());
        if (!models.isEmpty())
            return findModel(price, models);
        if (!price.found())
            return new Found(search(question, price), null);

        Topic topic = topic(price.remainingQuery(), earlier);
        if (topic == null) {
            List<Product> inRange = search(null, price);
            if (!inRange.isEmpty())
                return new Found(inRange, null);
            return new Found(nearest(null, price), OUTSIDE_PRICE);
        }
        Set<Long> categories = topic.matches().stream().limit(5).map(p -> p.getCategory().getId()).collect(Collectors.toSet());
        List<Product> inRange = search(topic.query(), price).stream()
                .filter(p -> categories.contains(p.getCategory().getId())).toList();
        if (!inRange.isEmpty())
            return new Found(inRange, null);
        return new Found(nearest(topic.matches().get(0).getCategory().getId(), price), OUTSIDE_PRICE);
    }

    /** Các số hiệu khách hỏi chính món đó, không kể số đứng sau "cho/hợp với" (hỏi món đi kèm). */
    private static List<String> modelNumbers(String query) {
        String text = VectorSearchService.foldDiacritics(
                Normalizer.normalize(query, Normalizer.Form.NFC).toLowerCase(Locale.ROOT));
        List<String> models = new ArrayList<>();
        Matcher m = MODEL_NUMBER.matcher(text);
        while (m.find()) {
            if (!FOR_ANOTHER.matcher(text.substring(0, m.start())).find())
                models.add(m.group(1));
        }
        return models;
    }

    /** Khách hỏi đúng một số hiệu: chỉ đưa hàng mang số hiệu đó; không có thì nói rõ và gợi ý món cùng loại. */
    private Found findModel(QueryPrice price, List<String> models) {
        String named = String.join(" ", models);
        Matcher before = Pattern.compile("(\\S+)\\s*-?\\s*" + models.get(0) + "[a-z]*").matcher(price.remainingQuery());
        String phrase = before.find() ? before.group() : named;   // "i5 14400": cụm khách gõ
        String word = phrase.equals(named) ? null : before.group(1);
        List<Product> inRange = withModels(candidates(named, phrase, price), models);
        if (!inRange.isEmpty())
            return new Found(inRange, null);
        List<Product> anyPrice = price.found() ? withModels(candidates(named, phrase, ANY_PRICE), models) : List.of();
        if (!anyPrice.isEmpty())
            return new Found(anyPrice, OUTSIDE_PRICE);
        List<Product> others = sameKind(word, models.get(0), price);
        return new Found(others, new Note(
                "(Cửa hàng không có sản phẩm mã " + named + ". Hãy nói rõ điều đó rồi gợi ý món khác bên dưới.)",
                "Shop chưa có sản phẩm mã " + named + "."));
    }

    /**
     * Món cùng loại với số hiệu khách hỏi mà shop không có: loại hàng nào có nhiều tên mang số hiệu cùng dạng
     * (cùng số chữ số, và cùng chữ đứng trước số nếu khách có gõ, như "card") thì lấy loại đó.
     * Hai loại ngang điểm thì lấy loại nằm sau (loại con đứng sau loại cha).
     */
    private List<Product> sameKind(String word, String model, QueryPrice price) {
        Pattern shape = Pattern.compile("(?<!\\d)\\d{" + model.length() + "}(?!\\d)");
        String hint = word == null ? "" : word.toLowerCase(Locale.ROOT);
        Category best = null;
        long bestScore = 0;
        for (Category category : catalog.categories()) {
            long score = byPrice(category.getId(), null, "price_asc").stream().filter(p -> {
                // Bộ PC và laptop ghi linh kiện trong ngoặc ("(i5-12400F / RTX 3050)"): số đó không phải mã của chính nó.
                String text = p.getName().replaceAll("\\([^)]*\\)", " ");
                return shape.matcher(text).find() && text.toLowerCase(Locale.ROOT).contains(hint);
            }).count();
            if (score > 0 && score >= bestScore) {
                best = category;
                bestScore = score;
            }
        }
        return best == null ? List.of() : nearest(best.getId(), price);
    }

    /** Tìm theo số hiệu và theo cụm khách gõ: "14400" không khớp "i5-14400F", còn "i5 14400" thì có. */
    private List<Product> candidates(String named, String phrase, QueryPrice price) {
        Map<Long, Product> merged = new LinkedHashMap<>();
        search(named, price).forEach(p -> merged.putIfAbsent(p.getId(), p));
        if (!phrase.equals(named))
            search(phrase, price).forEach(p -> merged.putIfAbsent(p.getId(), p));
        return List.copyOf(merged.values());
    }

    private static List<Product> withModels(List<Product> products, List<String> models) {
        List<Pattern> patterns = models.stream().map(n -> Pattern.compile("(?<!\\d)" + n + "(?!\\d)")).toList();
        return products.stream().filter(p -> {
            String text = p.getName() + " " + p.getConfigSummary();
            return patterns.stream().allMatch(pattern -> pattern.matcher(text).find());
        }).toList();
    }

    /**
     * Thứ khách đang hỏi mua: phần chữ ngoài giá của câu này; nếu không khớp hàng nào ("khoảng 30 triệu")
     * thì lấy từ câu hỏi gần nhất trước đó. {@code null} nếu chưa câu nào nhắc tới hàng.
     */
    private Topic topic(String current, List<Entry> earlier) {
        List<String> queries = new ArrayList<>();
        queries.add(current);
        for (int i = earlier.size() - 1; i >= 0; i--) {
            if (earlier.get(i).role().equals("user"))
                queries.add(QueryPrice.parse(earlier.get(i).text()).remainingQuery());
        }
        for (String query : queries) {
            if (query.isBlank())
                continue;
            List<Product> matches = search(query, ANY_PRICE);
            if (!matches.isEmpty())
                return new Topic(query, matches);
        }
        return null;
    }

    /** Không có món đúng tầm giá: lấy món đắt nhất còn trong ngân sách, ngân sách quá thấp thì lấy món rẻ nhất. */
    private List<Product> nearest(Long categoryId, QueryPrice price) {
        List<Product> found = byPrice(categoryId, price.max(), "price_desc");
        return found.isEmpty() ? byPrice(categoryId, null, "price_asc") : found;
    }

    private List<Product> search(String query, QueryPrice price) {
        // fastMode: dùng vector tại máy cho câu hỏi, không tốn thêm lượt gọi API tạo vector.
        return catalog.searchSemantic(query, null, null, price.min(), price.max(),
                        null, null, null, "semantic", 0, true)
                .page().getContent().stream().limit(MAX_CONTEXT_PRODUCTS).toList();
    }

    private List<Product> byPrice(Long categoryId, BigDecimal max, String sort) {
        return catalog.searchSemantic(null, categoryId, null, null, max, null, null, null, sort, 0, true)
                .page().getContent().stream().limit(MAX_CONTEXT_PRODUCTS).toList();
    }

    private String systemPrompt(Context context) {
        StringBuilder sb = new StringBuilder(INSTRUCTIONS);
        sb.append("\nLOẠI HÀNG ĐANG BÁN: ")
                .append(catalog.categories().stream().map(Category::getName).collect(Collectors.joining(", ")));
        sb.append("\n\nDANH SÁCH SẢN PHẨM\n");
        if (context.note() != null && !context.products().isEmpty()) sb.append(context.note().forModel()).append('\n');
        for (Product p : context.products().values()) {
            sb.append(productLine(p));
            String summary = p.getConfigSummary();
            if (summary != null && !summary.isBlank()) {
                sb.append(" | ").append(summary.length() > 160 ? summary.substring(0, 160) : summary);
            }
            sb.append('\n');
        }
        if (context.products().isEmpty())
            sb.append("(Không tìm thấy sản phẩm phù hợp với câu hỏi này.)\n");
        return sb.toString();
    }

    private static String withTags(Entry entry) {
        if (!entry.role().equals("assistant"))
            return entry.text();
        String text = entry.text();
        if (!entry.products().isEmpty()) {
            text += "\nSản phẩm đã giới thiệu: " + entry.products().stream()
                    .map(c -> c.name() + " [SP" + c.id() + "]").collect(Collectors.joining("; "));
        }
        // Câu cũ cũng giữ đúng định dạng đã yêu cầu, để mô hình không bắt chước rồi bỏ cặp thẻ.
        return "<traloi>" + text + "</traloi>";
    }

    /**
     * Mô hình đôi khi viết cả phần suy luận trước câu trả lời: chỉ lấy chữ trong cặp thẻ trả lời cuối cùng
     * (thiếu thẻ đóng thì lấy tới hết). Cặp thẻ phải mở ở đầu dòng hoặc đóng ở cuối câu, để thẻ chỉ được
     * nhắc tên giữa lời suy luận không cắt mất câu trả lời. Không có cặp nào như vậy thì giữ nguyên cả câu.
     */
    private static String customerText(String answer) {
        String inside = null;
        Matcher open = ANSWER_OPEN.matcher(answer);
        while (open.find()) {
            String[] parts = ANSWER_CLOSE.split(answer.substring(open.end()), 2);
            boolean startsLine = answer.substring(answer.lastIndexOf('\n', open.start()) + 1, open.start()).isBlank();
            boolean endsAnswer = parts.length == 2 && parts[1].isBlank();
            if ((startsLine || endsAnswer) && !parts[0].isBlank())
                inside = parts[0];
        }
        String text = inside != null ? inside : answer;
        return ANSWER_OPEN.matcher(ANSWER_CLOSE.matcher(text).replaceAll("")).replaceAll("").trim();
    }

    /** Chỉ tạo thẻ cho mã nằm trong danh sách đã đưa cho mô hình, rồi bỏ mã khỏi câu trả lời. */
    private Entry toEntry(String answer, Map<Long, Product> context) {
        String reply = customerText(answer);
        Set<Long> ids = new LinkedHashSet<>();
        Matcher m = PRODUCT_TAG.matcher(reply);
        while (m.find())
            ids.add(Long.parseLong(m.group(1)));
        List<ProductCard> cards = ids.stream().filter(context::containsKey).limit(MAX_CARDS).map(context::get)
                .map(this::card).collect(Collectors.toCollection(ArrayList::new));
        String text = PRODUCT_TAG.matcher(reply).replaceAll("")
                .replace("**", "")
                .replaceAll("[ \\t]+([,.;:!?])", "$1")
                .replaceAll("[ \\t]{2,}", " ")
                .trim();
        // Không lưu câu rỗng: khách thấy bong bóng trống và API có thể từ chối lịch sử ở lượt sau.
        if (text.isEmpty()) {
            text = cards.isEmpty() ? "Mình chưa trả lời được, bạn hỏi lại giúp mình nhé." : "Bạn xem sản phẩm dưới đây nhé.";
        }
        return new Entry("assistant", text, cards);
    }
}
