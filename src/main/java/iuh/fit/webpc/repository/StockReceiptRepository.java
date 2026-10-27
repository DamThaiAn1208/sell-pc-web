package iuh.fit.webpc.repository;

import iuh.fit.webpc.entity.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

public interface StockReceiptRepository extends JpaRepository<StockReceipt, Long> {
    Optional<StockReceipt> findByRequestKey(String requestKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from StockReceipt e where e.id = :id")
    Optional<StockReceipt> lockById(@Param("id") Long id);
}

