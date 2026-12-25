package app.domain.repository;

import app.domain.model.Client;
import app.domain.model.Visit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface VisitRepository extends JpaRepository<Visit, Long>, VisitRepositoryCustom {

    @Query("SELECT v.client.id FROM Visit v WHERE v.id = :id")
    Optional<Long> findClientIdById(@Param("id") Long id);

    @Query("SELECT v FROM Visit v JOIN FETCH v.client JOIN FETCH v.membership WHERE v.id = :id")
    Optional<Visit> findWithDetailsById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Visit v WHERE v.id = :id")
    Optional<Visit> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Visit v WHERE v.status = app.domain.model.VisitStatus.IN_PROGRESS AND v.client IN :clients ORDER BY v.id")
    List<Visit> findActiveByClientsForUpdate(@Param("clients") List<Client> clients);

    @Query("SELECT COUNT(v) FROM Visit v WHERE v.status = app.domain.model.VisitStatus.IN_PROGRESS")
    long countActiveVisits();

    @Query("SELECT v FROM Visit v WHERE v.client.id = :clientId ORDER BY v.id")
    List<Visit> findByClientId(@Param("clientId") Long clientId);

    @Query("SELECT (COUNT(v) > 0) FROM Visit v WHERE v.client.id = :clientId")
    boolean existsByClientId(@Param("clientId") Long clientId);

    @Query("SELECT (COUNT(v) > 0) FROM Visit v WHERE v.membership.id = :membershipId")
    boolean existsByMembershipId(@Param("membershipId") Long membershipId);

    @Query("SELECT (COUNT(v) > 0) FROM Visit v WHERE v.membership.id = :membershipId AND v.entryTime >= :from AND v.entryTime < :to")
    boolean existsByMembershipIdInPeriod(@Param("membershipId") Long membershipId, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Query("SELECT v FROM Visit v WHERE v.client.id = :clientId AND v.status = app.domain.model.VisitStatus.IN_PROGRESS")
    Optional<Visit> findActiveByClientId(@Param("clientId") Long clientId);

    @Query("SELECT (COUNT(v) > 0) FROM Visit v WHERE v.client.id = :clientId AND v.status = app.domain.model.VisitStatus.IN_PROGRESS")
    boolean existsActiveByClientId(@Param("clientId") Long clientId);

    @Query("SELECT (COUNT(v) > 0) FROM Visit v WHERE v.membership.id = :membershipId AND v.status = app.domain.model.VisitStatus.IN_PROGRESS")
    boolean existsActiveByMembershipId(@Param("membershipId") Long membershipId);

    @Query("SELECT (COUNT(v) > 0) FROM Visit v WHERE v.lockerNumber = :lockerNumber AND v.status = app.domain.model.VisitStatus.IN_PROGRESS")
    boolean existsActiveWithLocker(@Param("lockerNumber") String lockerNumber);

    @Query("SELECT v.lockerNumber FROM Visit v WHERE v.status = app.domain.model.VisitStatus.IN_PROGRESS AND v.lockerNumber IS NOT NULL")
    List<String> findActiveLockers();
}
