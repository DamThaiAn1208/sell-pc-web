package iuh.fit.webpc.config;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Locale;

/** Danh sách thông số mặc định của từng loại. Muốn thêm thông số hoặc thêm loại thì sửa ở đây. */
public final class CategoryAttributeDefaults {
    private CategoryAttributeDefaults() {}

    private record Spec(String code, String label, String type) {}

    private static Spec text(String code, String label) { return new Spec(code, label, "TEXT"); }
    private static Spec number(String code, String label) { return new Spec(code, label, "NUMBER"); }

    private static List<Spec> specsFor(String categoryName) {
        String name = categoryName.trim().toUpperCase(Locale.ROOT);
        if (name.startsWith("PC ")) {
            return List.of(text("cpu", "CPU"), text("ram", "RAM"), text("gpu", "VGA"), text("storage", "Ổ lưu trữ"));
        }
        return switch (name) {
            case "CPU" -> List.of(text("socket", "Socket"), number("cores", "Số nhân"), number("threads", "Số luồng"),
                    text("base_clock", "Xung cơ bản"), text("boost_clock", "Xung tối đa"), text("cache", "Bộ nhớ đệm"),
                    text("tdp", "TDP"), text("memory_support", "RAM hỗ trợ"));
            case "RAM" -> List.of(text("memory_type", "Chuẩn RAM"), text("capacity", "Dung lượng"), text("kit", "Số thanh"),
                    text("bus", "Tốc độ bus"), text("latency", "Độ trễ"));
            case "VGA" -> List.of(text("chip", "Chip đồ họa"), text("vram", "Dung lượng VRAM"), text("memory_type", "Loại bộ nhớ"),
                    text("memory_bus", "Băng thông"), text("power", "Công suất"));
            case "SSD" -> List.of(text("capacity", "Dung lượng"), text("interface", "Chuẩn giao tiếp"), text("form_factor", "Kích thước"),
                    text("read_speed", "Tốc độ đọc"), text("write_speed", "Tốc độ ghi"));
            case "MAINBOARD" -> List.of(text("socket", "Socket"), text("form_factor", "Kích thước"), number("ram_slots", "Số khe RAM"),
                    text("memory_type", "Loại RAM"));
            case "NGUỒN MÁY TÍNH" -> List.of(text("wattage", "Công suất"), text("efficiency", "Chứng nhận hiệu suất"), text("modular", "Kiểu dây"));
            case "MÀN HÌNH" -> List.of(text("size", "Kích thước"), text("resolution", "Độ phân giải"), text("panel", "Tấm nền"),
                    text("refresh_rate", "Tần số quét"), text("response_time", "Thời gian phản hồi"));
            case "CASE", "VỎ CASE" -> List.of(text("form_factor", "Hỗ trợ mainboard"), text("color", "Màu sắc"));
            case "LAPTOP" -> List.of(text("cpu", "CPU"), text("ram", "RAM"), text("storage", "Ổ lưu trữ"), text("gpu", "Card đồ họa"),
                    text("os", "Hệ điều hành"));
            case "BÀN PHÍM" -> List.of(text("connection", "Kết nối"), text("switch", "Loại switch"));
            case "CHUỘT" -> List.of(text("connection", "Kết nối"), text("dpi", "Độ phân giải DPI"));
            case "TAI NGHE" -> List.of(text("connection", "Kết nối"), text("microphone", "Microphone"));
            case "HDD" -> List.of(text("capacity", "Dung lượng"), text("interface", "Chuẩn giao tiếp"), text("form_factor", "Kích thước"));
            case "THẺ NHỚ / USB" -> List.of(text("type", "Loại"), text("capacity", "Dung lượng"), text("read_speed", "Tốc độ đọc"));
            case "TẢN NHIỆT" -> List.of(text("type", "Dạng tản nhiệt"), text("fan_size", "Kích thước quạt (mm)"), text("socket_support", "Socket hỗ trợ"),
                    text("noise", "Độ ồn (dBA)"));
            case "QUẠT MÁY TÍNH" -> List.of(text("fan_size", "Kích thước quạt (mm)"), text("speed", "Tốc độ quay (RPM)"), text("airflow", "Lưu lượng gió (CFM)"));
            case "LÓT CHUỘT" -> List.of(text("size", "Kích thước"), text("material", "Chất liệu"));
            case "WEBCAM" -> List.of(text("resolution", "Độ phân giải"), text("frame_rate", "Tốc độ khung hình"));
            case "LOA" -> List.of(text("connection", "Kết nối"), text("power", "Công suất"));
            default -> List.of();
        };
    }

    /** Thêm các thông số còn thiếu cho một loại; không sửa và không xóa thông số đã có. */
    public static void ensure(EntityManager em, Category category) {
        List<String> existing = em.createQuery("select a.code from CategoryAttribute a where a.category = :c", String.class)
                .setParameter("c", category).getResultList();
        int order = 0;
        for (Spec spec : specsFor(category.getName())) {
            order++;
            if (existing.contains(spec.code())) continue;
            CategoryAttribute attribute = new CategoryAttribute();
            attribute.setCategory(category);
            attribute.setCode(spec.code());
            attribute.setLabel(spec.label());
            attribute.setDataType(spec.type());
            attribute.setSortOrder(order);
            em.persist(attribute);
        }
    }
}
