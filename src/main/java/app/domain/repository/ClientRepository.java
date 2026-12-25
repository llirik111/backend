package app.domain.repository;

import app.domain.model.Client;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ClientRepository extends JpaRepository<Client, Long>, ClientRepositoryCustom {

    Optional<Client> findByPhone(String phone);

    Optional<Client> findByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Client c WHERE c.id = :id")
    Optional<Client> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Client c WHERE c.id IN (SELECT v.client.id FROM Visit v WHERE v.status = app.domain.model.VisitStatus.IN_PROGRESS) ORDER BY c.id")
    List<Client> lockClientsWithActiveVisits();

    @Query("SELECT DISTINCT c FROM Client c LEFT JOIN FETCH c.memberships ORDER BY c.id")
    List<Client> findAllWithMemberships();

    @Query("SELECT DISTINCT c FROM Client c LEFT JOIN FETCH c.memberships WHERE c.ownerId = :ownerId ORDER BY c.id")
    List<Client> findAllWithMembershipsByOwnerId(@Param("ownerId") Long ownerId);
}
