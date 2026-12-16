package app.repository;

import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    long countByRole(Role role);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.role = :role ORDER BY u.id ASC")
    List<User> findAllByRoleForUpdate(@Param("role") Role role);

    List<User> findAllBySubscriptionTier(SubscriptionTier subscriptionTier);

    @Query("SELECT u FROM User u WHERE " +
           "(:tier IS NULL OR u.subscriptionTier = :tier) AND " +
           "(:role IS NULL OR u.role = :role)")
    List<User> findAllWithFilters(@Param("tier") SubscriptionTier tierFilter,
                                  @Param("role") Role roleFilter);

    default List<User> findAll(SubscriptionTier tierFilter) {
        if (tierFilter == null) {
            return findAll();
        }
        return findAllBySubscriptionTier(tierFilter);
    }
}
