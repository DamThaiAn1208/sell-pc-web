package iuh.fit.webpc.repository;

import iuh.fit.webpc.entity.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {
    boolean existsByProductId(Long productId);
    List<StockMovement> findTop100ByProductIdOrderByCreatedAtDescIdDesc(Long productId);
}

