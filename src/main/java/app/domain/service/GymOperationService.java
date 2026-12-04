package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.NotFoundException;
import app.domain.exception.ValidationException;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.LockerUtils;
import app.domain.model.Membership;
import app.domain.model.Visit;
import app.domain.model.VisitStatus;
import app.domain.repository.MembershipRepository;
import app.domain.repository.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class GymOperationService {
    private final MembershipRepository membershipRepository;
    private final VisitRepository visitRepository;
    private final ClientService clientService;

    public GymOperationService(MembershipRepository membershipRepository, VisitRepository visitRepository, ClientService clientService) {
        this.membershipRepository = membershipRepository;
        this.visitRepository = visitRepository;
        this.clientService = clientService;
    }

    @Transactional
    public Visit checkIn(Long membershipId, LocalDateTime visitTime, String preferredLocker) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        LocalDateTime time = visitTime != null ? visitTime : LocalDateTime.now();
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
        String assignedLocker = allocateLocker(lockerToUse);

        Visit visit = Visit.start(client, membership, time, assignedLocker);
        return visitRepository.saveAndFlush(visit);
    }

    @Transactional
    public Visit checkOut(Long visitId, LocalDateTime exitTime) {
        if (visitId == null) throw new ValidationException("Visit id must not be null");
        Visit lockedVisit = visitRepository.findByIdForUpdate(visitId)
                .orElseThrow(() -> new NotFoundException("Visit not found with id: " + visitId));
        LocalDateTime time = exitTime != null ? exitTime : LocalDateTime.now();
        lockedVisit.complete(time);
        visitRepository.saveAndFlush(lockedVisit);
        return visitRepository.findWithDetailsById(lockedVisit.getId()).orElse(lockedVisit);
    }

    @Transactional
    public Membership freezeMembership(Long membershipId, int days, LocalDate requestDate) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        LockedMembership locked = lockMembershipWithOwner(membershipId);
        Membership membership = locked.membership();
        if (visitRepository.existsActiveByClientId(membership.getClientId())) {
            throw new ConflictException("Cannot freeze membership while client is currently inside the gym");
        }
        LocalDate date = requestDate != null ? requestDate : LocalDate.now();
        membership.freeze(days, date);
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public Membership unfreezeMembership(Long membershipId, LocalDate requestDate) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        LockedMembership locked = lockMembershipWithOwner(membershipId);
        Membership membership = locked.membership();
        LocalDate date = requestDate != null ? requestDate : LocalDate.now();
        membership.unfreeze(date);
        return membershipRepository.saveAndFlush(membership);
    }

    private LockedMembership lockMembershipWithOwner(Long membershipId) {
        Long clientId = membershipRepository.findClientIdById(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        Client client = clientService.getClientForUpdate(clientId);
        Membership membership = membershipRepository.findByIdForUpdate(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        if (!clientId.equals(membership.getClientId())) {
            throw new ConflictException("Membership ownership changed concurrently, please retry");
        }
        return new LockedMembership(client, membership);
    }

    private record LockedMembership(Client client, Membership membership) {
    }

    @Transactional(readOnly = true)
    public Visit getVisit(Long id) {
        if (id == null) throw new ValidationException("Visit id must not be null");
        return visitRepository.findWithDetailsById(id)
                .orElseThrow(() -> new NotFoundException("Visit not found with id: " + id));
    }

    @Transactional(readOnly = true)
    public List<Visit> listVisits(Long clientId, VisitStatus status) {
        return visitRepository.findByFilter(clientId, status);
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
