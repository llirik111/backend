package app.storage;

import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.repository.ClientRepository;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

public class InMemoryClientRepository {
    private final Map<Long, Client> clients = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(1);
    private Supplier<Set<Long>> activeClientIdsSupplier = Set::of;

    public void setActiveClientIdsSupplier(Supplier<Set<Long>> supplier) {
        this.activeClientIdsSupplier = supplier != null ? supplier : Set::of;
    }

    public Client save(Client client) {
        if (client.getId() == null) {
            client.setId(idSequence.getAndIncrement());
        }
        clients.put(client.getId(), client);
        return client;
    }

    public Client saveAndFlush(Client client) {
        return save(client);
    }

    public Optional<Client> findById(Long id) {
        return Optional.ofNullable(clients.get(id));
    }

    public Optional<Client> findByIdForUpdate(Long id) {
        return findById(id);
    }

    public List<Client> lockClientsWithActiveVisits() {
        Set<Long> activeIds = activeClientIdsSupplier.get();
        return clients.values().stream()
                .filter(c -> activeIds.contains(c.getId()))
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    public Optional<Client> findByPhone(String phone) {
        if (phone == null) return Optional.empty();
        String trimmed = phone.trim();
        return clients.values().stream().filter(c -> trimmed.equals(c.getPhone())).findFirst();
    }

    public Optional<Client> findByEmailIgnoreCase(String email) {
        if (email == null) return Optional.empty();
        String trimmed = email.trim();
        return clients.values().stream().filter(c -> trimmed.equalsIgnoreCase(c.getEmail())).findFirst();
    }

    public List<Client> findAll() {
        return new ArrayList<>(clients.values());
    }

    public List<Client> findByFilter(String query, ClientStatus status) {
        return findByFilter(null, query, status);
    }

    public List<Client> findByFilter(Long ownerId, String query, ClientStatus status) {
        String queryLower = (query != null && !query.trim().isEmpty()) ? query.trim().toLowerCase(Locale.ROOT) : null;
        return clients.values().stream()
                .filter(c -> {
                    if (ownerId != null && !ownerId.equals(c.getOwnerId())) return false;
                    if (status != null && c.getStatus() != status) return false;
                    if (queryLower != null) {
                        return c.getFullName().toLowerCase(Locale.ROOT).contains(queryLower)
                                || c.getPhone().toLowerCase(Locale.ROOT).contains(queryLower)
                                || c.getEmail().toLowerCase(Locale.ROOT).contains(queryLower);
                    }
                    return true;
                })
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    public List<Client> findAllWithMemberships() {
        return clients.values().stream()
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    public List<Client> findAllWithMembershipsByOwnerId(Long ownerId) {
        if (ownerId == null) return List.of();
        return clients.values().stream()
                .filter(c -> ownerId.equals(c.getOwnerId()))
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    public void deleteById(Long id) {
        clients.remove(id);
    }

    public boolean existsById(Long id) {
        return clients.containsKey(id);
    }

    public long count() {
        return clients.size();
    }

    public static ClientRepository create() {
        return create(new InMemoryClientRepository());
    }

    public static ClientRepository create(InMemoryClientRepository target) {
        return (ClientRepository) Proxy.newProxyInstance(
                ClientRepository.class.getClassLoader(),
                new Class<?>[]{ClientRepository.class},
                (proxy, method, args) -> {
                    for (Method m : target.getClass().getMethods()) {
                        if (m.getName().equals(method.getName()) && m.getParameterCount() == method.getParameterCount()) {
                            return m.invoke(target, args);
                        }
                    }
                    throw new UnsupportedOperationException("Unimplemented method in InMemoryClientRepository: " + method.getName());
                }
        );
    }
}
