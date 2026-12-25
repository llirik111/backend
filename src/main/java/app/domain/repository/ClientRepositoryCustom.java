package app.domain.repository;

import app.domain.model.Client;
import app.domain.model.ClientStatus;

import java.util.List;

public interface ClientRepositoryCustom {

    List<Client> findByFilter(Long ownerId, String query, ClientStatus status);

    default List<Client> findByFilter(String query, ClientStatus status) {
        return findByFilter(null, query, status);
    }
}
