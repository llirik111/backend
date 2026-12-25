package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ForbiddenException;
import app.domain.exception.UnauthorizedException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.AppUser;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.Role;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AccessControlServiceTest {

    private ClientRepository clientRepository;
    private MembershipRepository membershipRepository;
    private VisitRepository visitRepository;
    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private MutableClock clock;
    private AtomicReference<Actor> currentActor;
    private UserService userService;
    private ClientService clientService;
    private MembershipService membershipService;
    private GymOperationService gymOperationService;

    private AppUser alice;
    private AppUser bob;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        InMemoryClientRepository rawClients = new InMemoryClientRepository();
        InMemoryVisitRepository rawVisits = new InMemoryVisitRepository();
        rawClients.setActiveClientIdsSupplier(rawVisits::activeClientIds);
        clientRepository = InMemoryClientRepository.create(rawClients);
        membershipRepository = InMemoryMembershipRepository.create();
        visitRepository = InMemoryVisitRepository.create(rawVisits);
        userRepository = InMemoryUserRepository.create();
        passwordEncoder = new BCryptPasswordEncoder(4);
        clock = MutableClock.atNoonToday();
        currentActor = new AtomicReference<>(new Actor(null, null));
        Actor.Provider actorProvider = currentActor::get;

        userService = new UserService(userRepository, passwordEncoder, actorProvider);
        clientService = new ClientService(clientRepository, membershipRepository, visitRepository, userRepository, actorProvider);
        membershipService = new MembershipService(membershipRepository, visitRepository, clientService, actorProvider, clock);
        gymOperationService = new GymOperationService(membershipRepository, visitRepository, clientRepository, userRepository, clientService, actorProvider, clock);

        alice = userService.register("alice", "alicePass1");
        bob = userService.register("bob", "bobPass1");
        admin = userService.ensureAdminUser("admin", "adminPass1");
    }

    @Test
    void testUserRegistrationValidationAuthenticationAndAdminSelfProtection() {
        AppUser user = userService.register("  New_User@2026  ", "Secret123!");
        assertEquals("new_user@2026", user.getUsername());
        assertEquals(Role.USER, user.getRole());
        assertNotEquals("Secret123!", user.getPasswordHash());
        assertTrue(passwordEncoder.matches("Secret123!", user.getPasswordHash()));

        assertThrows(ConflictException.class, () -> userService.register("NEW_USER@2026", "Another123"));
        assertThrows(ValidationException.class, () -> userService.register("ab", "Secret123"));
        assertThrows(ValidationException.class, () -> userService.register("bad name", "Secret123"));
        assertThrows(ValidationException.class, () -> userService.register("valid_name", "12345"));
        assertThrows(ValidationException.class, () -> userService.register("valid_name", "a".repeat(73)));
        assertThrows(ValidationException.class, () -> userService.register("valid_name", "я".repeat(37)));

        assertEquals(user.getId(), userService.authenticate(" NEW_USER@2026 ", "Secret123!").getId());
        assertThrows(UnauthorizedException.class, () -> userService.authenticate("new_user@2026", "wrong"));

        currentActor.set(Actor.user(alice.getId()));
        assertThrows(ForbiddenException.class, () -> userService.listUsers(null, null));
        assertThrows(ForbiddenException.class, () -> userService.changeRole(bob.getId(), Role.ADMIN));
        assertThrows(ForbiddenException.class, () -> userService.lockUser(bob.getId()));

        currentActor.set(Actor.admin(admin.getId()));
        assertThrows(BusinessRuleException.class, () -> userService.changeRole(admin.getId(), Role.USER));
        assertThrows(BusinessRuleException.class, () -> userService.lockUser(admin.getId()));

        assertEquals(Role.ADMIN, userService.changeRole(user.getId(), Role.ADMIN).getRole());
        assertFalse(userService.lockUser(user.getId()).isEnabled());
        assertThrows(UnauthorizedException.class, () -> userService.authenticate("new_user@2026", "Secret123!"));
        assertTrue(userService.unlockUser(user.getId()).isEnabled());
    }

    @Test
    void testUserCannotIssueFreeOrTenYearOrBackdatedMembership() {
        currentActor.set(Actor.user(alice.getId()));
        Client aliceClient = clientService.createClient("Alice", "+79991119999", "alice99@test.com", LocalDate.of(1995, 3, 10));
        LocalDate today = LocalDate.now(clock);

        assertThrows(ForbiddenException.class, () ->
                membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.ZERO));
        assertThrows(ForbiddenException.class, () ->
                membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, today, 30, null, BigDecimal.valueOf(100)));
        assertThrows(ValidationException.class, () ->
                membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, today, 3650, null, null));
        assertThrows(ValidationException.class, () ->
                membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, today.minusDays(1), 30, null, null));
        assertTrue(membershipService.listMemberships(null, null, null).isEmpty());

        Membership pricedByTariff = membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, today, 30, null, null);
        assertEquals(0, new BigDecimal("4500.00").compareTo(pricedByTariff.getPrice()));
    }

    @Test
    void testUnauthenticatedAccessRejectedWithoutMutatingState() {
        currentActor.set(new Actor(null, null));
        assertThrows(UnauthorizedException.class, () ->
                clientService.createClient("Anon", "+79990000001", "anon@test.com", LocalDate.of(1990, 1, 1)));
        assertThrows(UnauthorizedException.class, () -> clientService.listClients(null, null));
        assertEquals(0L, clientRepository.count());
    }

    @Test
    void testResourceOwnershipIsolationAndUnchangedStateOnForbidden() {
        LocalDate today = LocalDate.now(clock);
        currentActor.set(Actor.user(alice.getId()));
        Client aliceClient = clientService.createClient("Alice Smith", "+79991110001", "alice@test.com", LocalDate.of(1995, 3, 10), "L-105");
        assertEquals(alice.getId(), aliceClient.getOwnerId());
        Membership aliceMembership = membershipService.createMembership(
                aliceClient.getId(), MembershipType.VISIT_BASED, today, 30, 5, null);
        Visit aliceVisit = gymOperationService.checkIn(aliceMembership.getId(), null);

        currentActor.set(Actor.user(bob.getId()));
        Client bobClient = clientService.createClient("Bob Jones", "+79992220002", "bob@test.com", LocalDate.of(1993, 7, 20));

        assertEquals(1, clientService.listClients(null, null).size());
        assertEquals(bobClient.getId(), clientService.listClients(null, null).get(0).getId());
        assertEquals(1, clientService.listClientsWithMemberships().size());
        assertTrue(membershipService.listMemberships(null, null, null).isEmpty());
        assertTrue(gymOperationService.listVisits(null, null).isEmpty());

        assertThrows(ForbiddenException.class, () -> clientService.getClient(aliceClient.getId()));
        assertThrows(ForbiddenException.class, () ->
                clientService.updateClient(aliceClient.getId(), "Hacked", "+79991110001", "hacked@test.com", LocalDate.of(1995, 3, 10)));
        assertThrows(ForbiddenException.class, () -> clientService.deleteClient(aliceClient.getId()));
        assertThrows(ForbiddenException.class, () ->
                membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, today, 30, null, null));
        assertThrows(ForbiddenException.class, () -> membershipService.listMemberships(aliceClient.getId(), null, null));
        assertThrows(ForbiddenException.class, () -> membershipService.getMembership(aliceMembership.getId()));
        assertThrows(ForbiddenException.class, () -> membershipService.cancelMembership(aliceMembership.getId()));
        assertThrows(ForbiddenException.class, () -> membershipService.deleteMembership(aliceMembership.getId()));
        assertThrows(ForbiddenException.class, () -> membershipService.transferMembership(aliceMembership.getId(), bobClient.getId()));
        assertThrows(ForbiddenException.class, () -> gymOperationService.freezeMembership(aliceMembership.getId(), 5));
        assertThrows(ForbiddenException.class, () -> gymOperationService.checkOut(aliceVisit.getId()));
        assertThrows(ForbiddenException.class, () -> gymOperationService.getVisit(aliceVisit.getId()));
        assertThrows(ForbiddenException.class, () -> gymOperationService.listVisits(aliceClient.getId(), null));

        currentActor.set(Actor.user(alice.getId()));
        Client unchangedClient = clientService.getClient(aliceClient.getId());
        assertEquals("Alice Smith", unchangedClient.getFullName());
        assertEquals("alice@test.com", unchangedClient.getEmail());
        Membership unchangedMembership = membershipService.getMembership(aliceMembership.getId());
        assertEquals(MembershipStatus.ACTIVE, unchangedMembership.getStatus());
        assertEquals(Integer.valueOf(4), unchangedMembership.getRemainingVisits());
        assertEquals(VisitStatus.IN_PROGRESS, gymOperationService.getVisit(aliceVisit.getId()).getStatus());
    }

    @Test
    void testCrossUserDomainMembershipTransferByOwner() {
        LocalDate today = LocalDate.now(clock);
        currentActor.set(Actor.user(alice.getId()));
        Client aliceClient = clientService.createClient("Alice", "+79991110011", "alice11@test.com", LocalDate.of(1995, 1, 1));
        Membership giftMembership = membershipService.createMembership(
                aliceClient.getId(), MembershipType.UNLIMITED, today, 30, null, null);

        currentActor.set(Actor.user(bob.getId()));
        Client bobClient = clientService.createClient("Bob", "+79992220022", "bob22@test.com", LocalDate.of(1992, 2, 2));
        assertThrows(ForbiddenException.class, () ->
                membershipService.transferMembership(giftMembership.getId(), bobClient.getId()));

        currentActor.set(Actor.user(alice.getId()));
        Membership transferred = membershipService.transferMembership(giftMembership.getId(), bobClient.getId());
        assertEquals(bobClient.getId(), transferred.getClientId());
        assertThrows(ForbiddenException.class, () -> membershipService.getMembership(giftMembership.getId()));

        currentActor.set(Actor.user(bob.getId()));
        assertEquals(1, membershipService.listMemberships(null, null, null).size());
        Visit bobVisit = gymOperationService.checkIn(giftMembership.getId(), "L-120");
        assertEquals(bobClient.getId(), bobVisit.getClientId());
    }

    @Test
    void testAdminServiceManagementAndLegacyUnownedDataAdoption() {
        LocalDate today = LocalDate.now(clock);
        Client legacyClient = clientRepository.save(
                Client.create("Legacy Member", "+79990009988", "legacy@test.com", LocalDate.of(1988, 4, 12)));
        assertNull(legacyClient.getOwnerId());

        currentActor.set(Actor.user(alice.getId()));
        assertTrue(clientService.listClients(null, null).isEmpty());
        assertThrows(ForbiddenException.class, () -> clientService.getClient(legacyClient.getId()));
        assertThrows(ForbiddenException.class, () -> clientService.blockClient(legacyClient.getId()));
        assertThrows(ForbiddenException.class, () -> clientService.assignOwner(legacyClient.getId(), alice.getId()));
        assertThrows(ForbiddenException.class, () -> clientService.seed(5, 1));
        assertThrows(ForbiddenException.class, () -> gymOperationService.getStats());
        assertThrows(ForbiddenException.class, () -> gymOperationService.forceCheckoutActiveVisits());

        currentActor.set(Actor.admin(admin.getId()));
        assertEquals(1, clientService.listClients(null, null).size());
        clientService.blockClient(legacyClient.getId());
        assertEquals(ClientStatus.BLOCKED, clientService.getClient(legacyClient.getId()).getStatus());
        clientService.unblockClient(legacyClient.getId());
        clientService.assignOwner(legacyClient.getId(), alice.getId());

        currentActor.set(Actor.user(alice.getId()));
        assertEquals(1, clientService.listClients(null, null).size());
        Membership m = membershipService.createMembership(
                legacyClient.getId(), MembershipType.UNLIMITED, today, 30, null, null);
        assertThrows(ForbiddenException.class, () ->
                membershipService.updateMembership(m.getId(), today.plusDays(90), BigDecimal.ZERO));
        gymOperationService.checkIn(m.getId(), "L-108");

        currentActor.set(Actor.admin(admin.getId()));
        Map<String, Object> beforeClose = gymOperationService.getStats();
        assertEquals(1L, beforeClose.get("activeVisits"));
        assertEquals(1, beforeClose.get("occupiedLockers"));

        assertEquals(1, gymOperationService.forceCheckoutActiveVisits());
        assertEquals(0L, gymOperationService.getStats().get("activeVisits"));
    }
}
