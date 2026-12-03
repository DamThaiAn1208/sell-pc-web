package iuh.fit.webpc.entity;

import java.util.Locale;
import java.util.Set;

public enum PcComponent {
    CPU("CPU"),
    GPU("VGA"),
    RAM("RAM"),
    STORAGE("SSD", "HDD"),
    MAINBOARD("Mainboard"),
    PSU("Nguồn máy tính"),
    CASE("Case", "Vỏ case"),
    COOLER("Tản nhiệt"),
    FAN("Quạt máy tính");

    private final Set<String> categoryNames;

    PcComponent(String... categoryNames) {
        this.categoryNames = Set.of(categoryNames);
    }

    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean matches(Category category) {
        if (category.isPcBuild())
            return false;
        for (Category current = category; current != null; current = current.getParent()) {
            if (categoryNames.stream().anyMatch(current.getName().strip()::equalsIgnoreCase))
                return true;
        }
        return false;
    }
}
