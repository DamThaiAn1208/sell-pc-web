package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.text.Normalizer;
import java.util.Locale;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Khai báo một loại sản phẩm có thông số gì, ví dụ loại RAM có "bus". */
@Entity
@Table(name = "category_attributes", uniqueConstraints = @UniqueConstraint(name = "uk_category_attribute", columnNames = {"category_id", "code"}))
@Getter
@Setter
@NoArgsConstructor
public class CategoryAttribute {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(length = 40, nullable = false)
    private String code;

    @Column(length = 100, nullable = false)
    private String label;

    /** TEXT hoặc NUMBER. */
    @Column(length = 16, nullable = false)
    private String dataType = "TEXT";

    @Column(nullable = false)
    private int sortOrder;

    /** Symbol id shown before this spec on product cards. */
    public String getIcon() {
        return switch (code == null ? "" : code) {
            case "socket", "socket_support", "cpu", "cpu_support", "cores", "threads", "chipset",
                    "architecture", "controller" -> "chip";
            case "chip", "gpu", "gpu_architecture", "integrated_graphics", "shader_count" -> "gpu";
            case "base_clock", "boost_clock", "bus", "memory_speed", "speed_class", "refresh_rate",
                    "speed", "frame_rate", "read_speed", "write_speed" -> "gauge";
            case "ram", "memory_type", "memory_support", "ram_slots", "max_memory", "vram", "kit",
                    "cache", "memory_bus", "dram", "ecc", "profile" -> "memory";
            case "capacity" -> switch (categoryName()) {
                case "RAM" -> "memory";
                case "SSD" -> "ssd";
                case "THẺ NHỚ / USB" -> "memory-card";
                default -> "disk";
            };
            case "storage", "recording", "rpm" -> "disk";
            case "nand", "tbw", "m2_slots" -> "ssd";
            case "tdp", "wattage", "power", "max_power", "voltage" -> "bolt";
            case "efficiency", "protections", "warranty" -> "shield";
            case "recommended_psu", "psu", "atx_standard", "psu_clearance" -> "psu";
            case "size" -> "MÀN HÌNH".equals(categoryName()) ? "monitor" : "ruler";
            case "resolution" -> "WEBCAM".equals(categoryName()) ? "camera" : "monitor";
            case "panel", "material", "materials" -> "layers";
            case "adaptive_sync" -> "refresh";
            case "brightness", "lighting", "rgb" -> "sun";
            case "contrast" -> "contrast";
            case "response_time", "latency", "timings" -> "timer";
            case "form_factor" -> switch (categoryName()) {
                case "CASE", "VỎ CASE" -> "board";
                case "SSD" -> "ssd";
                case "HDD" -> "disk";
                case "RAM" -> "memory";
                case "NGUỒN MÁY TÍNH" -> "psu";
                default -> "ruler";
            };
            case "dimensions", "gpu_clearance", "cooler_clearance", "slot_width" -> "ruler";
            case "color", "color_gamut" -> "palette";
            case "wifi" -> "plug";
            case "connection", "connector", "connectors", "power_connector", "modular" -> "cable";
            case "interface", "protocol", "pcie", "expansion_slots", "sata_ports", "outputs",
                    "rear_io", "front_io", "ports", "ethernet" -> "port";
            case "dpi" -> "target";
            case "switch" -> "keyboard";
            case "os" -> "window";
            case "microphone" -> "mic";
            case "audio", "noise" -> "sound";
            case "type" -> switch (categoryName()) {
                case "THẺ NHỚ / USB" -> "memory-card";
                case "TẢN NHIỆT" -> "fan";
                default -> "layers";
            };
            case "fan", "fan_size", "included_fans", "cooler", "boxed_cooler" -> "fan";
            case "airflow", "static_pressure" -> "airflow";
            case "bearing" -> "bearing";
            case "heatsink", "radiator_size", "radiator_support" -> "radiator";
            case "max_temperature" -> "thermometer";
            case "mainboard" -> "board";
            case "case", "drive_bays" -> "tower";
            case "stand", "vesa" -> "mount";
            case "model_number" -> "barcode";
            default -> "tag";
        };
    }

    public String iconFor(String value) {
        if (value == null || !("connection".equals(code) || "type".equals(code)))
            return getIcon();

        String normalized = Normalizer.normalize(value, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        if ("connection".equals(code)) {
            if (normalized.contains("bluetooth"))
                return "bluetooth";
            if (normalized.contains("không dây") || normalized.contains("wireless")
 || normalized.contains("wi-fi") || normalized.contains("wifi")) return "plug";
        }
        if ("type".equals(code)) {
            if ("TẢN NHIỆT".equals(categoryName())
 && (normalized.contains("nước") || normalized.contains("liquid") || normalized.contains("aio"))) {
                return "radiator";
            }
            if ("THẺ NHỚ / USB".equals(categoryName()) && normalized.contains("usb"))
                return "port";
        }
        return getIcon();
    }

    private String categoryName() {
        return category == null || category.getName() == null ? "" : category.getName().strip().toUpperCase(Locale.ROOT);
    }
}
