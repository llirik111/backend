package app.domain.repository;

import app.domain.model.Membership;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MembershipRepository extends JpaRepository<Membership, Long>, MembershipRepositoryCustom {

    @Query("SELECT m.client.id FROM Membership m WHERE m.id = :id")
    Optional<Long> findClientIdById(@Param("id") Long id);

    @Query("SELECT m FROM Membership m JOIN FETCH m.client WHERE m.id = :id")
    Optional<Membership> findWithClientById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Membership m JOIN FETCH m.client WHERE m.id = :id")
    Optional<Membership> findByIdForUpdate(@Param("id") Long id);

    @Query("SELECT m FROM Membership m JOIN FETCH m.client WHERE m.client.id = :clientId ORDER BY m.id")
    List<Membership> findByClientId(@Param("clientId") Long clientId);

    @Query("SELECT (COUNT(m) > 0) FROM Membership m WHERE m.client.id = :clientId")
    boolean existsByClientId(@Param("clientId") Long clientId);

    @Query("SELECT (COUNT(m) > 0) FROM Membership m WHERE m.client.id = :clientId " +
           "AND m.status IN (app.domain.model.MembershipStatus.ACTIVE, app.domain.model.MembershipStatus.FROZEN)")
    boolean existsActiveOrFrozenByClientId(@Param("clientId") Long clientId);
}
