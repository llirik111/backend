package app.domain.repository;

import app.domain.model.AppUser;
import app.domain.model.Role;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByUsername(String username);

    List<AppUser> findAllByOrderByIdAsc();

    List<AppUser> findByRoleOrderByIdAsc(Role role);

    List<AppUser> findByEnabledOrderByIdAsc(boolean enabled);

    List<AppUser> findByRoleAndEnabledOrderByIdAsc(Role role, boolean enabled);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AppUser u WHERE u.id = :id")
    Optional<AppUser> findByIdForUpdate(@Param("id") Long id);
}
