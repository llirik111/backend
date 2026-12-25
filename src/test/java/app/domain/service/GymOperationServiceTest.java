package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.Client;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.Visit;
import app.domain.model.VisitStatus;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GymOperationServiceTest {

    private ClientRepository clientRepository;
    private MembershipRepository membershipRepository;
    private InMemoryVisitRepository inMemoryVisitRepository;
    private VisitRepository visitRepository;
    private UserRepository userRepository;
    private MutableClock clock;
    private ClientService clientService;
    private MembershipService membershipService;
    private GymOperationService gymOperationService;
    private Client client1;
    private Client client2;
    private Membership membership1;

    @BeforeEach
    void setUp() {
        InMemoryClientRepository rawClients = new InMemoryClientRepository();
        inMemoryVisitRepository = new InMemoryVisitRepository();
        rawClients.setActiveClientIdsSupplier(inMemoryVisitRepository::activeClientIds);
        clientRepository = InMemoryClientRepository.create(rawClients);
        membershipRepository = InMemoryMembershipRepository.create();
        visitRepository = InMemoryVisitRepository.create(inMemoryVisitRepository);
        userRepository = InMemoryUserRepository.create();
        clock = MutableClock.atNoonToday();
        Actor.Provider actorProvider = () -> Actor.admin(null);
        clientService = new ClientService(clientRepository, membershipRepository, visitRepository, userRepository, actorProvider);
        membershipService = new MembershipService(membershipRepository, visitRepository, clientService, actorProvider, clock);
        gymOperationService = new GymOperationService(membershipRepository, visitRepository, clientRepository, userRepository, clientService, actorProvider, clock);

        client1 = clientService.createClient("Alice", "+79991111111", "alice@test.com", LocalDate.of(1990, 1, 1));
        client2 = clientService.createClient("Bob", "+79992222222", "bob@test.com", LocalDate.of(1992, 2, 2), "L-150");
        membership1 = membershipService.createMembership(client1.getId(), MembershipType.UNLIMITED, LocalDate.now(clock).minusDays(1), 30, null, BigDecimal.valueOf(3000));
    }

    @Test
    void testCheckInLockers() {
        Visit v1 = gymOperationService.checkIn(membership1.getId(), null);
        assertEquals("L-101", v1.getLockerNumber());
        assertEquals(VisitStatus.IN_PROGRESS, v1.getStatus());

        Membership m2 = membershipService.createMembership(client2.getId(), MembershipType.UNLIMITED, LocalDate.now(clock), 30, null, BigDecimal.valueOf(3000));
        Visit v2 = gymOperationService.checkIn(m2.getId(), null);
        assertEquals("L-150", v2.getLockerNumber());
    }

    @Test
    void testCheckInValidationAndSequentialLockerConflict() {
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(membership1.getId(), "L-999"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(membership1.getId(), "abc"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(membership1.getId(), "L-0101"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(membership1.getId(), "L-+101"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(membership1.getId(), "l-101"));

        gymOperationService.checkIn(membership1.getId(), "L-101");
        assertThrows(ConflictException.class, () -> gymOperationService.checkIn(membership1.getId(), null));

        Membership m2 = membershipService.createMembership(client2.getId(), MembershipType.UNLIMITED, LocalDate.now(clock), 30, null, BigDecimal.valueOf(3000));
        assertThrows(ConflictException.class, () -> gymOperationService.checkIn(m2.getId(), "L-101"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(m2.getId(), "L-0101"));
    }

    @Test
    void testCheckInBlockedCancelledOrExpiredByDateCannotBeBypassed() {
        clientService.blockClient(client1.getId());
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(membership1.getId(), null));

        clientService.unblockClient(client1.getId());
        membershipService.cancelMembership(membership1.getId());
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(membership1.getId(), null));

        Membership expired2020 = membershipService.createMembership(
                client2.getId(), MembershipType.UNLIMITED, LocalDate.of(2020, 1, 1), 30, null, BigDecimal.valueOf(3000));
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(expired2020.getId(), null));
    }

    @Test
    void testOneDayMembershipIsValidExactlyOneDayNotTwo() {
        LocalDate today = LocalDate.now(clock);
        Membership oneDay = membershipService.createMembership(client2.getId(), MembershipType.UNLIMITED, today, 1, null, null);
        assertEquals(today, oneDay.getStartDate());
        assertEquals(today, oneDay.getEndDate());

        Visit visitToday = gymOperationService.checkIn(oneDay.getId(), "L-125");
        clock.advanceHours(1);
        gymOperationService.checkOut(visitToday.getId());

        assertThrows(ConflictException.class, () -> gymOperationService.freezeMembership(oneDay.getId(), 3));

        clock.advanceDays(1);
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(oneDay.getId(), "L-125"));
    }

    @Test
    void testVisitBasedCheckInAndExpiration() {
        Membership vb = membershipService.createMembership(client2.getId(), MembershipType.VISIT_BASED, LocalDate.now(clock), 30, 1, BigDecimal.valueOf(1000));
        Visit v = gymOperationService.checkIn(vb.getId(), null);
        assertEquals(Integer.valueOf(0), membershipService.getMembership(vb.getId()).getRemainingVisits());
        assertEquals(MembershipStatus.EXPIRED, membershipService.getMembership(vb.getId()).getStatus());

        clock.advanceHours(1);
        gymOperationService.checkOut(v.getId());
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(vb.getId(), null));
    }

    @Test
    void testDaytimeCheckInHoursEvaluatedByServerClock() {
        LocalDate today = LocalDate.now(clock);
        Membership dt = membershipService.createMembership(client2.getId(), MembershipType.DAYTIME, today, 30, null, BigDecimal.valueOf(2000));
        clock.set(today.atTime(12, 0));
        Visit v = gymOperationService.checkIn(dt.getId(), null);
        assertNotNull(v);
        clock.set(today.atTime(13, 0));
        gymOperationService.checkOut(v.getId());

        clock.set(today.atTime(21, 0));
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(dt.getId(), null));
    }

    @Test
    void testCheckOutSuccessAndDuplicateRejection() {
        Visit v = gymOperationService.checkIn(membership1.getId(), "L-110");
        clock.advanceHours(1);
        Visit completed = gymOperationService.checkOut(v.getId());

        assertEquals(VisitStatus.COMPLETED, completed.getStatus());
        assertNotNull(completed.getExitTime());

        assertThrows(ConflictException.class, () -> gymOperationService.checkOut(v.getId()));
    }

    @Test
    void testSameDayRepeatedFreezeUnfreezeGivesZeroExtraDays() {
        LocalDate origEnd = membership1.getEndDate();
        for (int i = 0; i < 30; i++) {
            gymOperationService.freezeMembership(membership1.getId(), 7);
            gymOperationService.unfreezeMembership(membership1.getId());
        }
        Membership afterSpam = membershipService.getMembership(membership1.getId());
        assertEquals(origEnd, afterSpam.getEndDate());
        assertEquals(0, afterSpam.getFrozenDays());
        assertEquals(MembershipStatus.ACTIVE, afterSpam.getStatus());
    }

    @Test
    void testFreezeOnLastDaySurvivesWeekAndCanBeUnfrozenAndUsed() {
        LocalDate today = LocalDate.now(clock);
        Membership lastDayMembership = membershipService.createMembership(
                client2.getId(), MembershipType.UNLIMITED, today, 1, null, null);
        assertEquals(today, lastDayMembership.getEndDate());

        Membership frozen = gymOperationService.freezeMembership(lastDayMembership.getId(), 7);
        assertEquals(MembershipStatus.FROZEN, frozen.getStatus());
        assertEquals(today.plusDays(7), frozen.getEndDate());

        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(lastDayMembership.getId(), null));

        clock.advanceDays(7);
        Membership unfrozen = gymOperationService.unfreezeMembership(lastDayMembership.getId());
        assertEquals(MembershipStatus.ACTIVE, unfrozen.getStatus());
        assertEquals(today.plusDays(7), unfrozen.getEndDate());
        assertEquals(7, unfrozen.getFrozenDays());

        Visit visit = gymOperationService.checkIn(lastDayMembership.getId(), "L-140");
        assertNotNull(visit.getId());
        clock.advanceHours(1);
        gymOperationService.checkOut(visit.getId());

        clock.advanceDays(1);
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(lastDayMembership.getId(), "L-140"));
    }

    @Test
    void testPartialFreezeExtendsOnlyElapsedDays() {
        LocalDate origEnd = membership1.getEndDate();
        Membership frozen = gymOperationService.freezeMembership(membership1.getId(), 10);
        assertEquals(MembershipStatus.FROZEN, frozen.getStatus());
        assertEquals(origEnd.plusDays(10), frozen.getEndDate());

        clock.advanceDays(4);
        Membership unfrozen = gymOperationService.unfreezeMembership(membership1.getId());
        assertEquals(MembershipStatus.ACTIVE, unfrozen.getStatus());
        assertEquals(origEnd.plusDays(4), unfrozen.getEndDate());
        assertEquals(4, unfrozen.getFrozenDays());
    }

    @Test
    void testLockerPoolExhaustionUsesSingleQuery() {
        LocalDate today = LocalDate.now(clock);
        for (int i = 101; i <= 200; i++) {
            Client c = clientService.createClient("U" + i, "+799" + i + "000", "u" + i + "@t.com", LocalDate.of(1990, 1, 1));
            Membership m = membershipService.createMembership(c.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(1000));
            inMemoryVisitRepository.lockerQueryCalls.set(0);
            gymOperationService.checkIn(m.getId(), null);
            assertTrue(inMemoryVisitRepository.lockerQueryCalls.get() <= 1);
        }

        Client over = clientService.createClient("Over", "+79999999999", "over@t.com", LocalDate.of(1990, 1, 1));
        Membership overM = membershipService.createMembership(over.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(1000));
        assertThrows(BusinessRuleException.class, () -> gymOperationService.checkIn(overM.getId(), null));
    }
}
