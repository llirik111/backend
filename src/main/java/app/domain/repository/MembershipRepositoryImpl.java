package app.domain.repository;

import app.domain.model.DaytimeMembership;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.UnlimitedMembership;
import app.domain.model.VisitBasedMembership;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class MembershipRepositoryImpl implements MembershipRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public List<Membership> findByFilter(Long ownerId, Long clientId, MembershipType type, MembershipStatus status, LocalDate referenceDate) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Membership> cq = cb.createQuery(Membership.class);
        Root<Membership> root = cq.from(Membership.class);
        root.fetch("client", JoinType.INNER);

        List<Predicate> predicates = new ArrayList<>();
        if (ownerId != null) {
            predicates.add(cb.equal(root.get("client").get("ownerId"), ownerId));
        }
        if (clientId != null) {
            predicates.add(cb.equal(root.get("client").get("id"), clientId));
        }
        if (type != null) {
            Class<? extends Membership> targetClass = switch (type) {
                case UNLIMITED -> UnlimitedMembership.class;
                case VISIT_BASED -> VisitBasedMembership.class;
                case DAYTIME -> DaytimeMembership.class;
            };
            predicates.add(cb.equal(root.type(), targetClass));
        }
        if (status != null) {
            LocalDate today = referenceDate != null ? referenceDate : LocalDate.now();
            Predicate statusPredicate = switch (status) {
                case EXPIRED -> cb.or(
                        cb.equal(root.get("status"), MembershipStatus.EXPIRED),
                        cb.and(
                                cb.notEqual(root.get("status"), MembershipStatus.CANCELLED),
                                cb.lessThan(root.get("endDate"), today)
                        )
                );
                case ACTIVE, FROZEN -> cb.and(
                        cb.equal(root.get("status"), status),
                        cb.greaterThanOrEqualTo(root.get("endDate"), today)
                );
                case CANCELLED -> cb.equal(root.get("status"), MembershipStatus.CANCELLED);
            };
            predicates.add(statusPredicate);
        }

        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(Predicate[]::new));
        }
        cq.orderBy(cb.asc(root.get("id")));
        return entityManager.createQuery(cq).getResultList();
    }
}
