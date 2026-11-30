package iuh.fit.webpc.entity;

import jakarta.persistence.*;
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

    /** Symbol id in /images/spec-icons.svg shown before this spec on product cards. */
    public String getIcon() {
        return switch (code == null ? "" : code) {
            case "socket", "socket_support", "chip", "cpu", "cores", "threads" -> "chip";
            case "base_clock", "boost_clock", "bus", "refresh_rate", "speed", "frame_rate", "read_speed", "write_speed" -> "gauge";
            case "ram", "memory_type", "memory_support", "ram_slots", "vram", "kit", "cache", "memory_bus" -> "memory";
            case "capacity" -> category != null && "RAM".equals(category.getName()) ? "memory" : "disk";
            case "storage", "interface" -> "disk";
            case "tdp", "wattage", "power", "efficiency" -> "bolt";
            case "size", "resolution" -> "monitor";
            case "gpu" -> "gpu";
            case "panel" -> "layers";
            case "response_time", "latency" -> "timer";
            case "form_factor" -> "ruler";
            case "color" -> "palette";
            case "connection" -> "plug";
            case "switch" -> "keyboard";
            case "os" -> "window";
            case "modular" -> "cable";
            case "microphone" -> "mic";
            case "noise" -> "sound";
            case "type", "fan_size", "airflow" -> "fan";
            default -> "tag";
        };
    }
}
