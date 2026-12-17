package app.domain.repository;

import app.domain.model.AppUser;
import app.domain.model.Role;

import java.util.List;

public interface UserRepositoryCustom {
    List<AppUser> findByFilter(Role role, Boolean enabled);
}
