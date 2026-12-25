package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ForbiddenException;
import app.domain.exception.NotFoundException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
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
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
public class MembershipService {
    private final MembershipRepository membershipRepository;
    private final VisitRepository visitRepository;
    private final ClientService clientService;
    private final Actor.Provider actorProvider;
    private final Clock clock;

    public MembershipService(
            MembershipRepository membershipRepository,
            VisitRepository visitRepository,
            ClientService clientService,
            Actor.Provider actorProvider,
            Clock clock
    ) {
        this.membershipRepository = membershipRepository;
        this.visitRepository = visitRepository;
        this.clientService = clientService;
        this.actorProvider = actorProvider;
        this.clock = clock;
    }

    @Transactional
    public Membership createMembership(Long clientId, MembershipType type, LocalDate startDate, int durationDays, Integer totalVisits, BigDecimal price) {
        if (clientId == null) throw new ValidationException("Client id must not be null");
        if (type == null) throw new ValidationException("Membership type must not be null");
        Actor actor = clientService.resolveActiveActor();
        Client client = clientService.getClientForUpdateUnchecked(clientId);
        actor.requireOwnerOrAdmin(client.getOwnerId());

        LocalDate today = LocalDate.now(clock);
        LocalDate effectiveStart = startDate != null ? startDate : today;
        BigDecimal effectivePrice;
        if (!actor.isAdmin()) {
            if (price != null) {
                throw new ForbiddenException("Only administrator can specify custom membership price");
            }
            if (effectiveStart.isBefore(today)) {
                throw new ValidationException("Start date cannot be in the past");
            }
            effectivePrice = Membership.calculateStandardPrice(type, durationDays, totalVisits);
        } else {
            effectivePrice = price != null
                    ? price
                    : Membership.calculateStandardPrice(type, durationDays, totalVisits);
        }

        if (client.getStatus() == ClientStatus.BLOCKED) {
            throw new BusinessRuleException("Cannot issue membership to a blocked client");
        }
        Membership membership = switch (type) {
            case UNLIMITED -> UnlimitedMembership.create(client, effectiveStart, durationDays, effectivePrice);
            case VISIT_BASED -> {
                if (totalVisits == null || totalVisits <= 0 || totalVisits > Membership.MAX_TOTAL_VISITS) {
                    throw new ValidationException("Total visits must be between 1 and " + Membership.MAX_TOTAL_VISITS);
                }
                yield VisitBasedMembership.create(client, effectiveStart, durationDays, totalVisits, effectivePrice);
            }
            case DAYTIME -> DaytimeMembership.create(client, effectiveStart, durationDays, effectivePrice);
        };
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional(readOnly = true)
    public Membership getMembership(Long id) {
        Actor actor = clientService.resolveActiveActor();
        if (id == null) throw new ValidationException("Membership id must not be null");
        Membership membership = membershipRepository.findWithClientById(id)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + id));
        actor.requireOwnerOrAdmin(membership.getClient().getOwnerId());
        return membership;
    }

    @Transactional
    public Membership updateMembership(Long id, LocalDate endDate, BigDecimal price) {
        Actor actor = clientService.resolveActiveActor();
        actor.requireAdmin();
        LockedMembershipContext ctx = lockClientAndMembership(id);
        ctx.membership().update(endDate, price, LocalDate.now(clock));
        return membershipRepository.saveAndFlush(ctx.membership());
    }

    @Transactional
    public void deleteMembership(Long id) {
        Actor actor = clientService.resolveActiveActor();
        LockedMembershipContext ctx = lockClientAndMembership(id);
        actor.requireOwnerOrAdmin(ctx.client().getOwnerId());
        Membership membership = ctx.membership();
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
        Actor actor = clientService.resolveActiveActor();
        LockedMembershipContext ctx = lockClientAndMembership(id);
        actor.requireOwnerOrAdmin(ctx.client().getOwnerId());
        Membership membership = ctx.membership();
        if (visitRepository.existsActiveByMembershipId(membership.getId())) {
            throw new ConflictException("Cannot cancel membership while a visit is in progress");
        }
        membership.cancel(LocalDate.now(clock));
        return membershipRepository.saveAndFlush(membership);
    }

    @Transactional
    public Membership transferMembership(Long membershipId, Long targetClientId) {
        Actor actor = clientService.resolveActiveActor();
        if (membershipId == null || targetClientId == null) {
            throw new ValidationException("Membership id and target client id must not be null");
        }
        Long sourceClientId = membershipRepository.findClientIdById(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        if (sourceClientId.equals(targetClientId)) {
            Client sourceClient = clientService.getClientForUpdateUnchecked(sourceClientId);
            actor.requireOwnerOrAdmin(sourceClient.getOwnerId());
            throw new ConflictException("Membership is already owned by this client");
        }
        Long firstLockId = Math.min(sourceClientId, targetClientId);
        Long secondLockId = Math.max(sourceClientId, targetClientId);
        Client firstClient = clientService.getClientForUpdateUnchecked(firstLockId);
        Client secondClient = clientService.getClientForUpdateUnchecked(secondLockId);
        Client sourceClient = sourceClientId.equals(firstLockId) ? firstClient : secondClient;
        Client targetClient = targetClientId.equals(firstLockId) ? firstClient : secondClient;

        actor.requireOwnerOrAdmin(sourceClient.getOwnerId());
        Membership membership = getMembershipForUpdate(membershipId);
        if (!sourceClientId.equals(membership.getClientId())) {
            throw new ConflictException("Membership ownership changed concurrently, please retry");
        }
        if (membership.getStatus() == MembershipStatus.CANCELLED || membership.isExpiredOn(LocalDate.now(clock))) {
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
        Actor actor = clientService.resolveActiveActor();
        LocalDate today = LocalDate.now(clock);
        if (actor.isAdmin()) {
            return membershipRepository.findByFilter(null, clientId, type, status, today);
        }
        if (clientId != null) {
            Client client = clientService.getClient(clientId);
            return membershipRepository.findByFilter(actor.userId(), client.getId(), type, status, today);
        }
        return membershipRepository.findByFilter(actor.userId(), null, type, status, today);
    }

    private LockedMembershipContext lockClientAndMembership(Long membershipId) {
        if (membershipId == null) throw new ValidationException("Membership id must not be null");
        Long clientId = membershipRepository.findClientIdById(membershipId)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + membershipId));
        Client client = clientService.getClientForUpdateUnchecked(clientId);
        Membership membership = getMembershipForUpdate(membershipId);
        if (!clientId.equals(membership.getClientId())) {
            throw new ConflictException("Membership ownership changed concurrently, please retry");
        }
        membership.setClient(client);
        return new LockedMembershipContext(client, membership);
    }

    private Membership getMembershipForUpdate(Long id) {
        if (id == null) throw new ValidationException("Membership id must not be null");
        return membershipRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Membership not found with id: " + id));
    }

    private record LockedMembershipContext(Client client, Membership membership) {
    }
}
