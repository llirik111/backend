package app.storage;

import app.domain.model.Client;
import app.domain.model.Visit;
import app.domain.model.VisitStatus;
import app.domain.repository.VisitRepository;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

public class InMemoryVisitRepository {
    private final Map<Long, Visit> visits = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(1);
    public final AtomicInteger lockerQueryCalls = new AtomicInteger(0);

    public Set<Long> activeClientIds() {
        return visits.values().stream()
                .filter(v -> v.getStatus() == VisitStatus.IN_PROGRESS && v.getClientId() != null)
                .map(Visit::getClientId)
                .collect(Collectors.toSet());
    }

    public Visit save(Visit visit) {
        if (visit.getId() == null) {
            visit.setId(idSequence.getAndIncrement());
        }
        visits.put(visit.getId(), visit);
        return visit;
    }

    public Visit saveAndFlush(Visit visit) {
        return save(visit);
    }

    public List<Visit> saveAllAndFlush(Iterable<Visit> entities) {
        List<Visit> saved = new ArrayList<>();
        for (Visit v : entities) {
            saved.add(save(v));
        }
        return saved;
    }

    public void acquireLockerAllocationLock() {
    }

    public long[] countActiveVisitsAndOccupiedLockers() {
        List<Visit> active = visits.values().stream()
                .filter(v -> v.getStatus() == VisitStatus.IN_PROGRESS)
                .toList();
        long occupied = active.stream()
                .map(Visit::getLockerNumber)
                .filter(l -> l != null)
                .distinct()
                .count();
        return new long[]{active.size(), occupied};
    }

    public Optional<Visit> findById(Long id) {
        return Optional.ofNullable(visits.get(id));
    }

    public Optional<Long> findClientIdById(Long id) {
        return findById(id).map(Visit::getClientId);
    }

    public Optional<Visit> findWithDetailsById(Long id) {
        return findById(id);
    }

    public Optional<Visit> findByIdForUpdate(Long id) {
        return findById(id);
    }

    public List<Visit> findActiveByClientsForUpdate(List<Client> clients) {
        Set<Long> clientIds = clients.stream().map(Client::getId).collect(Collectors.toSet());
        return visits.values().stream()
                .filter(v -> v.getStatus() == VisitStatus.IN_PROGRESS && clientIds.contains(v.getClientId()))
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    public long countActiveVisits() {
        return visits.values().stream().filter(v -> v.getStatus() == VisitStatus.IN_PROGRESS).count();
    }

    public List<Visit> findAll() {
        return new ArrayList<>(visits.values());
    }

    public List<Visit> findByClientId(Long clientId) {
        if (clientId == null) return List.of();
        return visits.values().stream().filter(v -> clientId.equals(v.getClientId())).toList();
    }

    public List<Visit> findByFilter(Long clientId, VisitStatus status) {
        return findByFilter(null, clientId, status);
    }

    public List<Visit> findByFilter(Long ownerId, Long clientId, VisitStatus status) {
        return visits.values().stream()
                .filter(v -> {
                    if (ownerId != null) {
                        Long vOwnerId = v.getClient() != null ? v.getClient().getOwnerId() : null;
                        if (!ownerId.equals(vOwnerId)) return false;
                    }
                    if (clientId != null && !clientId.equals(v.getClientId())) return false;
                    if (status != null && v.getStatus() != status) return false;
                    return true;
                })
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .toList();
    }

    public Optional<Visit> findActiveByClientId(Long clientId) {
        if (clientId == null) return Optional.empty();
        return visits.values().stream()
                .filter(v -> clientId.equals(v.getClientId()) && v.getStatus() == VisitStatus.IN_PROGRESS)
                .findFirst();
    }

    public boolean existsByClientId(Long clientId) {
        if (clientId == null) return false;
        return visits.values().stream().anyMatch(v -> clientId.equals(v.getClientId()));
    }

    public boolean existsByMembershipId(Long membershipId) {
        if (membershipId == null) return false;
        return visits.values().stream().anyMatch(v -> membershipId.equals(v.getMembershipId()));
    }

    public boolean existsByMembershipIdInPeriod(Long membershipId, LocalDateTime from, LocalDateTime to) {
        if (membershipId == null || from == null || to == null) return false;
        return visits.values().stream()
                .anyMatch(v -> membershipId.equals(v.getMembershipId())
                        && !v.getEntryTime().isBefore(from)
                        && v.getEntryTime().isBefore(to));
    }

    public boolean existsActiveByClientId(Long clientId) {
        if (clientId == null) return false;
        return visits.values().stream()
                .anyMatch(v -> clientId.equals(v.getClientId()) && v.getStatus() == VisitStatus.IN_PROGRESS);
    }

    public boolean existsActiveByMembershipId(Long membershipId) {
        if (membershipId == null) return false;
        return visits.values().stream()
                .anyMatch(v -> membershipId.equals(v.getMembershipId()) && v.getStatus() == VisitStatus.IN_PROGRESS);
    }

    public boolean existsActiveWithLocker(String lockerNumber) {
        lockerQueryCalls.incrementAndGet();
        if (lockerNumber == null) return false;
        return visits.values().stream()
                .anyMatch(v -> lockerNumber.equals(v.getLockerNumber()) && v.getStatus() == VisitStatus.IN_PROGRESS);
    }

    public List<String> findActiveLockers() {
        lockerQueryCalls.incrementAndGet();
        return visits.values().stream()
                .filter(v -> v.getStatus() == VisitStatus.IN_PROGRESS && v.getLockerNumber() != null)
                .map(Visit::getLockerNumber)
                .toList();
    }

    public static VisitRepository create() {
        return create(new InMemoryVisitRepository());
    }

    public static VisitRepository create(InMemoryVisitRepository target) {
        return (VisitRepository) Proxy.newProxyInstance(
                VisitRepository.class.getClassLoader(),
                new Class<?>[]{VisitRepository.class},
                (proxy, method, args) -> {
                    for (Method m : target.getClass().getMethods()) {
                        if (m.getName().equals(method.getName()) && m.getParameterCount() == method.getParameterCount()) {
                            return m.invoke(target, args);
                        }
                    }
                    throw new UnsupportedOperationException("Unimplemented method in InMemoryVisitRepository: " + method.getName());
                }
        );
    }
}
