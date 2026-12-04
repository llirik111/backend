package app.domain.repository;

import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;

import java.util.List;

public interface MembershipRepositoryCustom {
    List<Membership> findByFilter(Long clientId, MembershipType type, MembershipStatus status);
}
