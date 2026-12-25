package app.domain.repository;

import app.domain.model.Visit;
import app.domain.model.VisitStatus;

import java.util.List;

public interface VisitRepositoryCustom {

    void acquireLockerAllocationLock();

    long[] countActiveVisitsAndOccupiedLockers();

    List<Visit> findByFilter(Long ownerId, Long clientId, VisitStatus status);

    default List<Visit> findByFilter(Long clientId, VisitStatus status) {
        return findByFilter(null, clientId, status);
    }
}
