package app.domain.repository;

import app.domain.model.Visit;
import app.domain.model.VisitStatus;

import java.util.List;

public interface VisitRepositoryCustom {
    List<Visit> findByFilter(Long clientId, VisitStatus status);
}
