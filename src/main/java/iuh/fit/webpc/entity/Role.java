package iuh.fit.webpc.entity;

public enum Role {
    ADMIN("Quản trị viên"),
    CUSTOMER("Khách hàng");

    private final String label;
    Role(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

