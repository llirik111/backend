package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.NotFoundException;
import app.domain.exception.ValidationException;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.DaytimeMembership;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.UnlimitedMembership;
import app.domain.model.VisitBasedMembership;
import app.domain.repository.MembershipRepository;
import app.domain.repository.VisitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Service
public class MembershipService {
    private final MembershipRepository membershipRepository;
    private final VisitRepository visitRepository;
    private final ClientService clientService;

    public MembershipService(MembershipRepository membershipRepository, VisitRepository visitRepository, ClientService clientService) {
        this.membershipRepository = membershipRepository;
        this.visitRepository = visitRepository;
        this.clientService = clientService;
    }

    @Transactional
    public Membership createMembership(Long clientId, MembershipType type, LocalDate startDate, int durationDays, Integer totalVisits, BigDecimal price) {
        if (clientId == null) throw new ValidationException("Client id must not be null");
        if (type == null) throw new ValidationException("Membership type must not be null");
        Client client = clientService.getClientForUpdate(clientId);
        if (client.getStatus() == ClientStatus.BLOCKED) {
            throw new BusinessRuleException("Cannot issue membership to a blocked client");
        }
        Membership membership = switch (type) {
            case UNLIMITED -> UnlimitedMembership.create(client, startDate, durationDays, price);
            case VISIT_BASED -> {
                if (totalVisits == null || totalVisits <= 0) {
                    throw new ValidationException("Total visits must be specified and positive for visit-based membership");
                }
                yield VisitBasedMembership.create(client, startDate, durationDays, totalVisits, price);
            }
            case DAYTIME -> DaytimeMembership.create(client, startDate, durationDays, price);
        };
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional(readOnly = true)
    public Membership getMembership(Long id) {
        if (id == null) throw new ValidationException("Membership id must not be null");
        return membershipRepository.findWithClientById(id)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + id));
    }

    @Transactional
    public Membership updateMembership(Long id, LocalDate endDate, BigDecimal price) {
        Membership membership = getMembershipForUpdate(id);
        membership.update(endDate, price);
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public void deleteMembership(Long id) {
        Membership membership = getMembershipForUpdate(id);
        if (visitRepository.existsActiveByMembershipId(membership.getId())) {
            throw new ConflictException("Cannot delete membership while client is using it inside the gym");
        }
        if (visitRepository.existsByMembershipId(membership.getId())) {
            throw new ConflictException("Cannot delete membership with visit history; cancel it instead");
        }
        membershipRepository.deleteById(membership.getId());
    }

    @Transactional
    public Membership cancelMembership(Long id) {
        Membership membership = getMembershipForUpdate(id);
        if (visitRepository.existsActiveByMembershipId(membership.getId())) {
            throw new ConflictException("Cannot cancel membership while a visit is in progress");
        }
        membership.cancel();
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public Membership transferMembership(Long membershipId, Long targetClientId) {
        if (membershipId == null || targetClientId == null) {
            throw new ValidationException("Membership id and target client id must not be null");
        }
        Long sourceClientId = membershipRepository.findClientIdById(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        if (sourceClientId.equals(targetClientId)) {
            throw new ConflictException("Membership is already owned by this client");
        }
        Long firstLockId = Math.min(sourceClientId, targetClientId);
        Long secondLockId = Math.max(sourceClientId, targetClientId);
        Client firstClient = clientService.getClientForUpdate(firstLockId);
        Client secondClient = clientService.getClientForUpdate(secondLockId);
        Client targetClient = targetClientId.equals(firstLockId) ? firstClient : secondClient;

        Membership membership = getMembershipForUpdate(membershipId);
        if (membership.getClientId().equals(targetClientId)) {
            throw new ConflictException("Membership is already owned by this client");
        }
        if (!sourceClientId.equals(membership.getClientId())) {
            throw new ConflictException("Membership ownership changed concurrently, please retry");
        }
        if (membership.getStatus() == MembershipStatus.CANCELLED || membership.getStatus() == MembershipStatus.EXPIRED) {
            throw new BusinessRuleException("Cannot transfer cancelled or expired membership");
        }
        if (visitRepository.existsActiveByMembershipId(membershipId)) {
            throw new ConflictException("Cannot transfer membership while a visit is in progress");
        }
        if (targetClient.getStatus() == ClientStatus.BLOCKED) {
            throw new BusinessRuleException("Cannot transfer membership to a blocked client");
        }
        membership.setClient(targetClient);
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional(readOnly = true)
    public List<Membership> listMemberships(Long clientId, MembershipType type, MembershipStatus status) {
        return membershipRepository.findByFilter(clientId, type, status);
    }

    private Membership getMembershipForUpdate(Long id) {
        if (id == null) throw new ValidationException("Membership id must not be null");
        return membershipRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + id));
    }
}
