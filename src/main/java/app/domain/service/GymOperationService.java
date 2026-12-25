package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.NotFoundException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.LockerUtils;
import app.domain.model.Membership;
import app.domain.model.Visit;
import app.domain.model.VisitStatus;
import app.domain.repository.ClientRepository;
import app.domain.repository.MembershipRepository;
import app.domain.repository.UserRepository;
import app.domain.repository.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class GymOperationService {
    private static final int TOTAL_LOCKERS = 100;

    private final MembershipRepository membershipRepository;
    private final VisitRepository visitRepository;
    private final ClientRepository clientRepository;
    private final UserRepository userRepository;
    private final ClientService clientService;
    private final Actor.Provider actorProvider;
    private final Clock clock;

    public GymOperationService(
            MembershipRepository membershipRepository,
            VisitRepository visitRepository,
            ClientRepository clientRepository,
            UserRepository userRepository,
            ClientService clientService,
            Actor.Provider actorProvider,
            Clock clock
    ) {
        this.membershipRepository = membershipRepository;
        this.visitRepository = visitRepository;
        this.clientRepository = clientRepository;
        this.userRepository = userRepository;
        this.clientService = clientService;
        this.actorProvider = actorProvider;
        this.clock = clock;
    }

    @Transactional
    public Visit checkIn(Long membershipId, String preferredLocker) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        LocalDateTime time = LocalDateTime.now(clock);
        LockedMembership locked = lockMembershipWithOwner(membershipId);
        Client client = locked.client();
        Membership membership = locked.membership();
        if (client.getStatus() == ClientStatus.BLOCKED) {
            throw new BusinessRuleException("Client account is blocked. Check-in denied.");
        }
        if (visitRepository.existsActiveByClientId(client.getId())) {
            throw new ConflictException("Client is already checked in and inside the gym");
        }

        membership.validateCheckIn(time);
        membership.applyCheckIn(time);
        membershipRepository.saveAndFlush(membership);

        String lockerToUse = (preferredLocker != null && !preferredLocker.trim().isEmpty())
                ? preferredLocker.trim()
                : client.getPreferredLocker();
        visitRepository.acquireLockerAllocationLock();
        String assignedLocker = allocateLocker(lockerToUse);

        Visit visit = Visit.start(client, membership, time, assignedLocker);
        return visitRepository.saveAndFlush(visit);
    }

    @Transactional
    public Visit checkOut(Long visitId) {
        Actor actor = clientService.resolveActiveActor();
        if (visitId == null) throw new ValidationException("Visit id must not be null");
        Long clientId = visitRepository.findClientIdById(visitId)
                .orElseThrow(() -> new NotFoundException("Visit not found with id: " + visitId));
        Client client = clientService.getClientForUpdateUnchecked(clientId);
        actor.requireOwnerOrAdmin(client.getOwnerId());
        Visit lockedVisit = visitRepository.findByIdForUpdate(visitId)
                .orElseThrow(() -> new NotFoundException("Visit not found with id: " + visitId));
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime exitTime = now.isBefore(lockedVisit.getEntryTime()) ? lockedVisit.getEntryTime() : now;
        lockedVisit.complete(exitTime);
        visitRepository.saveAndFlush(lockedVisit);
        return visitRepository.findWithDetailsById(lockedVisit.getId()).orElse(lockedVisit);
    }

    @Transactional
    public Membership freezeMembership(Long membershipId, int days) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        LockedMembership locked = lockMembershipWithOwner(membershipId);
        Membership membership = locked.membership();
        if (visitRepository.existsActiveByClientId(membership.getClientId())) {
            throw new ConflictException("Cannot freeze membership while client is currently inside the gym");
        }
        LocalDate today = LocalDate.now(clock);
        if (visitRepository.existsByMembershipIdInPeriod(membership.getId(), today.atStartOfDay(), today.plusDays(1).atStartOfDay())) {
            throw new ConflictException("Cannot freeze membership on a day when it was already used");
        }
        membership.freeze(days, today);
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public Membership unfreezeMembership(Long membershipId) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        LockedMembership locked = lockMembershipWithOwner(membershipId);
        Membership membership = locked.membership();
        membership.unfreeze(LocalDate.now(clock));
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public int forceCheckoutActiveVisits() {
        clientService.resolveActiveActor().requireAdmin();
        List<Client> lockedClients = clientRepository.lockClientsWithActiveVisits();
        if (lockedClients.isEmpty()) {
            return 0;
        }
        List<Visit> activeVisits = visitRepository.findActiveByClientsForUpdate(lockedClients);
        LocalDateTime now = LocalDateTime.now(clock);
        for (Visit visit : activeVisits) {
            visit.complete(now.isBefore(visit.getEntryTime()) ? visit.getEntryTime() : now);
        }
        if (!activeVisits.isEmpty()) {
            visitRepository.saveAllAndFlush(activeVisits);
        }
        return activeVisits.size();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> getStats() {
        clientService.resolveActiveActor().requireAdmin();
        long[] visitCounts = visitRepository.countActiveVisitsAndOccupiedLockers();
        long activeVisits = visitCounts[0];
        int occupiedLockers = (int) visitCounts[1];
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalUsers", userRepository.count());
        stats.put("totalClients", clientRepository.count());
        stats.put("activeVisits", activeVisits);
        stats.put("occupiedLockers", occupiedLockers);
        stats.put("availableLockers", Math.max(0, TOTAL_LOCKERS - occupiedLockers));
        return stats;
    }

    private LockedMembership lockMembershipWithOwner(Long membershipId) {
        Actor actor = clientService.resolveActiveActor();
        Long clientId = membershipRepository.findClientIdById(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        Client client = clientService.getClientForUpdateUnchecked(clientId);
        actor.requireOwnerOrAdmin(client.getOwnerId());
        Membership membership = membershipRepository.findByIdForUpdate(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        if (!clientId.equals(membership.getClientId())) {
            throw new ConflictException("Membership ownership changed concurrently, please retry");
        }
        membership.setClient(client);
        return new LockedMembership(client, membership);
    }

    private record LockedMembership(Client client, Membership membership) {
    }

    @Transactional(readOnly = true)
    public Visit getVisit(Long id) {
        Actor actor = clientService.resolveActiveActor();
        if (id == null) throw new ValidationException("Visit id must not be null");
        Visit visit = visitRepository.findWithDetailsById(id)
                .orElseThrow(() -> new NotFoundException("Visit not found with id: " + id));
        actor.requireOwnerOrAdmin(visit.getClient().getOwnerId());
        return visit;
    }

    @Transactional(readOnly = true)
    public List<Visit> listVisits(Long clientId, VisitStatus status) {
        Actor actor = clientService.resolveActiveActor();
        if (actor.isAdmin()) {
            return visitRepository.findByFilter(null, clientId, status);
        }
        if (clientId != null) {
            Client client = clientService.getClient(clientId);
            return visitRepository.findByFilter(actor.userId(), client.getId(), status);
        }
        return visitRepository.findByFilter(actor.userId(), null, status);
    }

    private String allocateLocker(String preferredLocker) {
        String requested = LockerUtils.normalizeOptional(preferredLocker);
        if (requested != null) {
            if (visitRepository.existsActiveWithLocker(requested)) {
                throw new ConflictException("Locker " + requested + " is currently in use");
            }
            return requested;
        }
        Set<String> occupied = new HashSet<>(visitRepository.findActiveLockers());
        for (int i = 101; i <= 200; i++) {
            String candidate = "L-" + i;
            if (!occupied.contains(candidate)) {
                return candidate;
            }
        }
        throw new BusinessRuleException("No available lockers currently");
    }
}
