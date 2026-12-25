package app.domain.repository;

import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;

import java.time.LocalDate;
import java.util.List;

public interface MembershipRepositoryCustom {

    List<Membership> findByFilter(Long ownerId, Long clientId, MembershipType type, MembershipStatus status, LocalDate referenceDate);

    default List<Membership> findByFilter(Long ownerId, Long clientId, MembershipType type, MembershipStatus status) {
        return findByFilter(ownerId, clientId, type, status, LocalDate.now());
    }

    default List<Membership> findByFilter(Long clientId, MembershipType type, MembershipStatus status) {
        return findByFilter(null, clientId, type, status, LocalDate.now());
    }
}
