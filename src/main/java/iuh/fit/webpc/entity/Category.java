package iuh.fit.webpc.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "categories")
public class Category {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(length = 120, nullable = false)
    public String name;

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "parent_id", nullable = true)
    public Category parent;

    @Column(nullable = false)
    public int sortOrder = 0;

    @Column(nullable = false)
    public boolean active = true;

    public Long getId() { return id; }
    public String getName() { return name; }
    public Category getParent() { return parent; }
    public int getSortOrder() { return sortOrder; }
    public boolean getActive() { return active; }
    public boolean isActive() { return active; }
}

