package iuh.fit.webpc.config;

import iuh.fit.webpc.entity.Category;
import iuh.fit.webpc.entity.CategoryAttribute;
import jakarta.persistence.EntityManager;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Danh sách thông số mặc định của từng loại. Muốn thêm thông số hoặc thêm loại thì sửa ở đây. */
public final class CategoryAttributeDefaults {
    private CategoryAttributeDefaults() {
    }

    private record Spec(String code, String label, String type) {
    }

    private static Spec text(String code, String label) {
        return new Spec(code, label, "TEXT");
    }

    private static Spec number(String code, String label) {
        return new Spec(code, label, "NUMBER");
    }

    private static List<Spec> specsFor(Category category) {
        if (category.isPcBuild()) {
            return List.of(text("cpu", "CPU"), text("ram", "RAM"), text("gpu", "VGA"), text("storage", "Ổ lưu trữ"),
                    text("mainboard", "Bo mạch chủ"), text("psu", "Nguồn"), text("case", "Vỏ máy"),
                    text("cooler", "Tản nhiệt"), text("os", "Hệ điều hành"), text("fan", "Quạt máy tính"));
        }
        String name = category.getName().trim().toUpperCase(Locale.ROOT);
        return switch (name) {
            case "CPU" -> List.of(text("socket", "Socket"), number("cores", "Số nhân"), number("threads", "Số luồng"),
                    text("base_clock", "Xung cơ bản"), text("boost_clock", "Xung tối đa"), text("cache", "Bộ nhớ đệm"),
                    text("tdp", "TDP / Công suất cơ bản"), text("memory_support", "RAM hỗ trợ"),
                    text("model_number", "Mã linh kiện"), text("architecture", "Kiến trúc"),
                    text("integrated_graphics", "Đồ họa tích hợp"), text("pcie", "PCI Express"),
                    text("boxed_cooler", "Tản nhiệt đi kèm"), text("max_temperature", "Nhiệt độ tối đa"),
                    text("max_power", "Công suất turbo tối đa"));
            case "RAM" -> List.of(text("memory_type", "Chuẩn RAM"), text("capacity", "Dung lượng"), text("kit", "Cấu hình bộ nhớ"),
                    text("bus", "Tốc độ truyền"), text("latency", "Độ trễ CAS"), text("model_number", "Mã linh kiện"),
                    text("form_factor", "Dạng mô-đun"), text("timings", "Timing"), text("voltage", "Điện áp"),
                    text("profile", "Hồ sơ bộ nhớ"), text("ecc", "ECC"), text("rgb", "Đèn RGB"));
            case "VGA" -> List.of(text("chip", "Chip đồ họa"), text("vram", "Dung lượng VRAM"), text("memory_type", "Loại bộ nhớ"),
                    text("memory_bus", "Độ rộng bus bộ nhớ"), text("power", "Công suất đồ họa"),
                    text("model_number", "Mã linh kiện"), text("gpu_architecture", "Kiến trúc GPU"),
                    text("shader_count", "Số nhân xử lý GPU"), text("boost_clock", "Xung boost"),
                    text("memory_speed", "Tốc độ bộ nhớ"), text("pcie", "PCI Express"), text("outputs", "Cổng xuất hình"),
                    text("power_connector", "Đầu cấp nguồn"), text("recommended_psu", "Nguồn hệ thống khuyến nghị"),
                    text("dimensions", "Kích thước card"), text("slot_width", "Độ dày theo khe"));
            case "SSD" -> List.of(text("capacity", "Dung lượng"), text("interface", "Giao tiếp"), text("form_factor", "Kích thước"),
                    text("read_speed", "Đọc tuần tự tối đa"), text("write_speed", "Ghi tuần tự tối đa"),
                    text("model_number", "Mã linh kiện"), text("protocol", "Giao thức"), text("nand", "Loại NAND"),
                    text("tbw", "Độ bền ghi (TBW)"), text("warranty", "Bảo hành hãng"), text("controller", "Bộ điều khiển"),
                    text("dram", "Bộ đệm DRAM"), text("heatsink", "Tản nhiệt"));
            case "MAINBOARD" -> List.of(text("socket", "Socket"), text("form_factor", "Chuẩn bo mạch"), number("ram_slots", "Số khe RAM"),
                    text("memory_type", "Loại RAM"), text("model_number", "Mã linh kiện"), text("chipset", "Chipset"),
                    text("cpu_support", "CPU hỗ trợ"), text("max_memory", "Dung lượng RAM tối đa"),
                    text("memory_speed", "Tốc độ RAM hỗ trợ"), text("expansion_slots", "Khe mở rộng"),
                    text("m2_slots", "Khe M.2 lưu trữ"), text("sata_ports", "Cổng SATA"), text("ethernet", "Mạng LAN"),
                    text("wifi", "Kết nối không dây"), text("rear_io", "Cổng kết nối phía sau"), text("audio", "Âm thanh"));
            case "NGUỒN MÁY TÍNH" -> List.of(text("wattage", "Công suất định mức"), text("efficiency", "Chứng nhận hiệu suất"),
                    text("modular", "Kiểu dây"), text("model_number", "Mã linh kiện"), text("form_factor", "Kích cỡ nguồn"),
                    text("atx_standard", "Chuẩn ATX"), text("fan_size", "Kích thước quạt"), text("connectors", "Đầu cắm nguồn"),
                    text("protections", "Mạch bảo vệ"), text("dimensions", "Kích thước"), text("warranty", "Bảo hành hãng"));
            case "MÀN HÌNH" -> List.of(text("size", "Kích thước"), text("resolution", "Độ phân giải"), text("panel", "Tấm nền"),
                    text("refresh_rate", "Tần số quét"), text("response_time", "Thời gian phản hồi"),
                    text("model_number", "Mã linh kiện"), text("brightness", "Độ sáng"), text("contrast", "Độ tương phản"),
                    text("color_gamut", "Dải màu"), text("ports", "Cổng kết nối"), text("adaptive_sync", "Đồng bộ khung hình"),
                    text("vesa", "Ngàm VESA"), text("stand", "Chỉnh chân đế"));
            case "CASE", "VỎ CASE" -> List.of(text("form_factor", "Bo mạch hỗ trợ"), text("color", "Màu sắc"),
                    text("model_number", "Mã linh kiện"), text("dimensions", "Kích thước vỏ"),
                    text("gpu_clearance", "Chiều dài VGA tối đa"), text("cooler_clearance", "Chiều cao tản CPU tối đa"),
                    text("psu_clearance", "Nguồn hỗ trợ"), text("included_fans", "Quạt đi kèm"),
                    text("radiator_support", "Két tản nhiệt hỗ trợ"), text("drive_bays", "Khay ổ đĩa"),
                    text("front_io", "Cổng mặt trước"), text("materials", "Vật liệu"));
            case "LAPTOP" -> List.of(text("cpu", "CPU"), text("ram", "RAM"), text("storage", "Ổ lưu trữ"), text("gpu", "Card đồ họa"),
                    text("os", "Hệ điều hành"));
            case "BÀN PHÍM" -> List.of(text("connection", "Kết nối"), text("switch", "Loại switch"));
            case "CHUỘT" -> List.of(text("connection", "Kết nối"), text("dpi", "Độ phân giải DPI"));
            case "TAI NGHE" -> List.of(text("connection", "Kết nối"), text("microphone", "Microphone"));
            case "HDD" -> List.of(text("capacity", "Dung lượng"), text("interface", "Chuẩn giao tiếp"), text("form_factor", "Kích thước"),
                    text("model_number", "Mã linh kiện"), text("rpm", "Tốc độ quay"), text("cache", "Bộ nhớ đệm"),
                    text("recording", "Công nghệ ghi"), text("warranty", "Bảo hành hãng"));
            case "THẺ NHỚ / USB" -> List.of(text("type", "Loại"), text("capacity", "Dung lượng"), text("read_speed", "Đọc tối đa"),
                    text("write_speed", "Ghi tối đa"), text("model_number", "Mã linh kiện"), text("interface", "Giao tiếp"),
                    text("speed_class", "Chuẩn tốc độ thẻ"), text("warranty", "Bảo hành hãng"));
            case "TẢN NHIỆT" -> List.of(text("type", "Dạng tản nhiệt"), text("fan_size", "Kích thước quạt (mm)"), text("socket_support", "Socket hỗ trợ"),
                    text("noise", "Độ ồn (dBA)"), text("model_number", "Mã linh kiện"), text("dimensions", "Kích thước tản"),
                    text("speed", "Tốc độ quạt"), text("airflow", "Lưu lượng gió"), text("connector", "Đầu cắm"),
                    text("radiator_size", "Kích thước két tản"), text("tdp", "Công suất tản nhiệt công bố"));
            case "QUẠT MÁY TÍNH" -> List.of(text("fan_size", "Kích thước quạt (mm)"), text("speed", "Tốc độ quay (RPM)"),
                    text("airflow", "Lưu lượng gió (CFM)"), text("model_number", "Mã linh kiện"), text("noise", "Độ ồn"),
                    text("static_pressure", "Áp suất tĩnh"), text("connector", "Đầu cắm"), text("bearing", "Vòng bi"),
                    text("lighting", "Đèn"));
            case "LÓT CHUỘT" -> List.of(text("size", "Kích thước"), text("material", "Chất liệu"));
            case "WEBCAM" -> List.of(text("resolution", "Độ phân giải"), text("frame_rate", "Tốc độ khung hình"));
            case "LOA" -> List.of(text("connection", "Kết nối"), text("power", "Công suất"));
            default -> List.of();
        };
    }

    /** Thêm các thông số còn thiếu và cập nhật các nhãn mặc định dễ hiểu nhầm. */
    public static void ensure(EntityManager em, Category category) {
        var existing = em.createQuery("select a from CategoryAttribute a where a.category = :c", CategoryAttribute.class)
                .setParameter("c", category).getResultList().stream()
                .collect(Collectors.toMap(CategoryAttribute::getCode, Function.identity()));
        int order = 0;
        for (Spec spec : specsFor(category)) {
            order++;
            CategoryAttribute attribute = existing.get(spec.code());
            if (attribute != null) {
                if (isOldDefaultLabel(category, attribute))
                    attribute.setLabel(spec.label());
                continue;
            }
            attribute = new CategoryAttribute();
            attribute.setCategory(category);
            attribute.setCode(spec.code());
            attribute.setLabel(spec.label());
            attribute.setDataType(spec.type());
            attribute.setSortOrder(order);
            em.persist(attribute);
        }
    }

    private static boolean isOldDefaultLabel(Category category, CategoryAttribute attribute) {
        String label = attribute.getLabel();
        return switch (attribute.getCode()) {
            case "memory_bus" -> "Băng thông".equals(label);
            case "read_speed" -> "Tốc độ đọc".equals(label);
            case "write_speed" -> "Tốc độ ghi".equals(label);
            case "bus" -> "Tốc độ bus".equals(label);
            case "power" -> "VGA".equalsIgnoreCase(category.getName()) && "Công suất".equals(label);
            default -> false;
        };
    }
}
