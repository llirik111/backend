package app.domain.repository;

import app.domain.model.Visit;
import app.domain.model.VisitStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.util.ArrayList;
import java.util.List;

public class VisitRepositoryImpl implements VisitRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void acquireLockerAllocationLock() {
        entityManager.createNativeQuery("SELECT id FROM locker_allocator WHERE id = 1 FOR UPDATE").getSingleResult();
    }

    @Override
    public long[] countActiveVisitsAndOccupiedLockers() {
        Object[] row = (Object[]) entityManager.createQuery(
                "SELECT COUNT(v), COUNT(DISTINCT v.lockerNumber) FROM Visit v WHERE v.status = app.domain.model.VisitStatus.IN_PROGRESS"
        ).getSingleResult();
        long activeVisits = row[0] != null ? ((Number) row[0]).longValue() : 0L;
        long occupiedLockers = row[1] != null ? ((Number) row[1]).longValue() : 0L;
        return new long[]{activeVisits, occupiedLockers};
    }

    @Override
    public List<Visit> findByFilter(Long ownerId, Long clientId, VisitStatus status) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Visit> cq = cb.createQuery(Visit.class);
        Root<Visit> root = cq.from(Visit.class);
        root.fetch("client", JoinType.INNER);
        root.fetch("membership", JoinType.INNER);

        List<Predicate> predicates = new ArrayList<>();
        if (ownerId != null) {
            predicates.add(cb.equal(root.get("client").get("ownerId"), ownerId));
        }
        if (clientId != null) {
            predicates.add(cb.equal(root.get("client").get("id"), clientId));
        }
        if (status != null) {
            predicates.add(cb.equal(root.get("status"), status));
        }

        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(Predicate[]::new));
        }
        cq.orderBy(cb.asc(root.get("id")));
        return entityManager.createQuery(cq).getResultList();
    }
}
