package app.domain.repository;

import app.domain.model.AppUser;
import app.domain.model.Role;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

import java.util.ArrayList;
import java.util.List;

public class UserRepositoryImpl implements UserRepositoryCustom {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public List<AppUser> findByFilter(Role role, Boolean enabled) {
        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<AppUser> cq = cb.createQuery(AppUser.class);
        Root<AppUser> root = cq.from(AppUser.class);

        List<Predicate> predicates = new ArrayList<>();
        if (role != null) {
            predicates.add(cb.equal(root.get("role"), role));
        }
        if (enabled != null) {
            predicates.add(cb.equal(root.get("enabled"), enabled));
        }

        if (!predicates.isEmpty()) {
            cq.where(predicates.toArray(Predicate[]::new));
        }
        cq.orderBy(cb.asc(root.get("id")));
        return entityManager.createQuery(cq).getResultList();
    }
}
