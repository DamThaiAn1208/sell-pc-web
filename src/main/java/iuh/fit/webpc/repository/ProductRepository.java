package iuh.fit.webpc.repository;

import iuh.fit.webpc.entity.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    interface BrandOption {
        String getBrand();
    }

    Optional<Product> findByCode(String code);
    List<Product> findAllByCodeIn(Collection<String> codes);
    boolean existsByCategoryId(Long categoryId);
    Optional<Product> findFirstByCategoryIdAndActiveTrueAndStockGreaterThanOrderByIdDesc(Long categoryId, int stock);

    @Query("select distinct p.category.id from Product p where p.active = true")
    List<Long> findActiveCategoryIds();

    @Query("select distinct p.brand from Product p where p.active = true and p.brand is not null and p.brand <> '' order by p.brand")
    List<String> findActiveBrands();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Product e where e.id = :id")
    Optional<Product> lockById(@Param("id") Long id);
}

