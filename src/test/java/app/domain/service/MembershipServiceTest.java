package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.NotFoundException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.Client;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.Visit;
import app.domain.repository.ClientRepository;
import app.domain.repository.MembershipRepository;
import app.domain.repository.UserRepository;
import app.domain.repository.VisitRepository;
import app.storage.InMemoryClientRepository;
import app.storage.InMemoryMembershipRepository;
import app.storage.InMemoryUserRepository;
import app.storage.InMemoryVisitRepository;
import app.storage.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class MembershipServiceTest {

    private ClientRepository clientRepository;
    private MembershipRepository membershipRepository;
    private VisitRepository visitRepository;
    private UserRepository userRepository;
    private MutableClock clock;
    private ClientService clientService;
    private MembershipService membershipService;
    private Client testClient;

    @BeforeEach
    void setUp() {
        clientRepository = InMemoryClientRepository.create();
        membershipRepository = InMemoryMembershipRepository.create();
        visitRepository = InMemoryVisitRepository.create();
        userRepository = InMemoryUserRepository.create();
        clock = MutableClock.atNoonToday();
        Actor.Provider actorProvider = () -> Actor.admin(null);
        clientService = new ClientService(clientRepository, membershipRepository, visitRepository, userRepository, actorProvider);
        membershipService = new MembershipService(membershipRepository, visitRepository, clientService, actorProvider, clock);
        testClient = clientService.createClient("Test User", "+79991234567", "test@test.com", LocalDate.of(1990, 1, 1));
    }

    @Test
    void testCreateMembershipTypesAndExactInclusiveDuration() {
        LocalDate start = LocalDate.now(clock);
        Membership oneDay = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, start, 1, null, null);
        assertNotNull(oneDay.getId());
        assertEquals(start, oneDay.getStartDate());
        assertEquals(start, oneDay.getEndDate());
        assertEquals(0, new BigDecimal("150.00").compareTo(oneDay.getPrice()));

        Membership unl = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, start, 30, null, BigDecimal.valueOf(3000));
        assertEquals(start.plusDays(29), unl.getEndDate());
        assertEquals(MembershipStatus.ACTIVE, unl.getStatus());

        Membership vb = membershipService.createMembership(testClient.getId(), MembershipType.VISIT_BASED, start, 30, 5, null);
        assertEquals(Integer.valueOf(5), vb.getTotalVisits());
        assertEquals(Integer.valueOf(5), vb.getRemainingVisits());
        assertEquals(0, new BigDecimal("2500.00").compareTo(vb.getPrice()));

        Membership dt = membershipService.createMembership(testClient.getId(), MembershipType.DAYTIME, start, 30, null, null);
        assertEquals(MembershipType.DAYTIME, dt.getType());
        assertEquals(0, new BigDecimal("3000.00").compareTo(dt.getPrice()));
    }

    @Test
    void testCreateMembershipValidation() {
        LocalDate today = LocalDate.now(clock);
        assertThrows(ValidationException.class, () ->
                membershipService.createMembership(null, MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(1000)));
        assertThrows(NotFoundException.class, () ->
                membershipService.createMembership(999L, MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(1000)));

        clientService.blockClient(testClient.getId());
        assertThrows(BusinessRuleException.class, () ->
                membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(1000)));

        clientService.unblockClient(testClient.getId());
        assertThrows(ValidationException.class, () ->
                membershipService.createMembership(testClient.getId(), null, today, 30, null, BigDecimal.valueOf(1000)));
        assertThrows(ValidationException.class, () ->
                membershipService.createMembership(testClient.getId(), MembershipType.VISIT_BASED, today, 30, null, BigDecimal.valueOf(1000)));
        assertThrows(ValidationException.class, () ->
                membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, today, 366, null, BigDecimal.valueOf(1000)));
    }

    @Test
    void testUpdateMembership() {
        LocalDate start = LocalDate.now(clock);
        LocalDate extendedEnd = start.plusMonths(2);
        Membership m = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, start, 30, null, BigDecimal.valueOf(3000));
        Membership updated = membershipService.updateMembership(m.getId(), extendedEnd, BigDecimal.valueOf(4000));
        assertEquals(extendedEnd, updated.getEndDate());
        assertEquals(BigDecimal.valueOf(4000), updated.getPrice());

        assertThrows(ValidationException.class, () ->
                membershipService.updateMembership(m.getId(), null, BigDecimal.valueOf(-100)));
        assertThrows(ValidationException.class, () ->
                membershipService.updateMembership(m.getId(), null, null));
        assertThrows(ValidationException.class, () ->
                membershipService.updateMembership(m.getId(), start.minusDays(1), null));

        Membership expiredByDate = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, LocalDate.of(2020, 1, 1), 30, null, BigDecimal.valueOf(3000));
        assertThrows(ConflictException.class, () ->
                membershipService.updateMembership(expiredByDate.getId(), extendedEnd, BigDecimal.valueOf(3500)));
        assertEquals(1, membershipService.listMemberships(testClient.getId(), null, MembershipStatus.EXPIRED).size());
        assertEquals(1, membershipService.listMemberships(testClient.getId(), null, MembershipStatus.ACTIVE).size());
    }

    @Test
    void testCancelAndTransferMembership() {
        LocalDate today = LocalDate.now(clock);
        Client other = clientService.createClient("Other User", "+79997654321", "other@test.com", LocalDate.of(1992, 2, 2));
        Membership m = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(3000));
        Visit v = visitRepository.save(Visit.start(testClient, m, LocalDateTime.now(clock), "L-101"));

        assertThrows(ConflictException.class, () -> membershipService.cancelMembership(m.getId()));
        assertThrows(ConflictException.class, () -> membershipService.transferMembership(m.getId(), other.getId()));

        v.complete(LocalDateTime.now(clock).plusHours(1));
        Membership transferred = membershipService.transferMembership(m.getId(), other.getId());
        assertEquals(other.getId(), transferred.getClientId());

        Membership cancelled = membershipService.cancelMembership(m.getId());
        assertEquals(MembershipStatus.CANCELLED, cancelled.getStatus());
        assertThrows(BusinessRuleException.class, () -> membershipService.transferMembership(m.getId(), testClient.getId()));

        Membership expiredByDate = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, LocalDate.of(2020, 1, 1), 30, null, BigDecimal.valueOf(3000));
        assertThrows(BusinessRuleException.class, () -> membershipService.transferMembership(expiredByDate.getId(), other.getId()));
    }

    @Test
    void testDeletePreservesVisitHistory() {
        LocalDate today = LocalDate.now(clock);
        Membership unused = membershipService.createMembership(testClient.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(3000));
        Membership used = membershipService.createMembership(testClient.getId(), MembershipType.VISIT_BASED, today, 30, 5, BigDecimal.valueOf(1500));
        Visit v = visitRepository.save(Visit.start(testClient, used, LocalDateTime.now(clock), "L-101"));
        v.complete(LocalDateTime.now(clock).plusHours(1));

        List<Membership> unlOnly = membershipService.listMemberships(null, MembershipType.UNLIMITED, null);
        assertEquals(1, unlOnly.size());

        assertThrows(ConflictException.class, () -> membershipService.deleteMembership(used.getId()));
        assertNotNull(visitRepository.findById(v.getId()).orElse(null));

        membershipService.deleteMembership(unused.getId());
        assertThrows(NotFoundException.class, () -> membershipService.getMembership(unused.getId()));
    }
}
