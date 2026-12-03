package iuh.fit.webpc.entity;

public enum OrderStatus {
    PENDING("Chờ duyệt"),
    APPROVED("Đã duyệt"),
    SHIPPING("Đang giao"),
    COMPLETED("Hoàn tất"),
    CANCELLED("Đã hủy");

    private final String label;

    OrderStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

