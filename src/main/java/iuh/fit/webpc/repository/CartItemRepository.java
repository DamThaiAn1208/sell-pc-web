package iuh.fit.webpc.repository;

import iuh.fit.webpc.entity.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findByAccountId(Long accountId);
    Optional<CartItem> findByAccountIdAndProductId(Long accountId, Long productId);
    void deleteByAccountId(Long accountId);
    boolean existsByProductId(Long productId);
}

