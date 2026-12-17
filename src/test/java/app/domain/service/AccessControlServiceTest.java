package app.domain.service;

import app.domain.exception.ForbiddenException;
import app.domain.exception.UnauthorizedException;
import app.domain.model.Actor;
import app.domain.model.AppUser;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.GymStats;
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
import app.storage.TestActorProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class AccessControlServiceTest {

    private ClientRepository clientRepository;
    private MembershipRepository membershipRepository;
    private VisitRepository visitRepository;
    private UserRepository userRepository;
    private TestActorProvider actorProvider;
    private UserService userService;
    private ClientService clientService;
    private MembershipService membershipService;
    private GymOperationService gymOperationService;

    private AppUser alice;
    private AppUser bob;
    private AppUser admin;

    @BeforeEach
    void setUp() {
        clientRepository = InMemoryClientRepository.create();
        membershipRepository = InMemoryMembershipRepository.create();
        visitRepository = InMemoryVisitRepository.create();
        userRepository = InMemoryUserRepository.create();
        actorProvider = new TestActorProvider(new Actor(null, null));

        userService = new UserService(userRepository, new BCryptPasswordEncoder(4), actorProvider);
        clientService = new ClientService(clientRepository, membershipRepository, visitRepository, userRepository, actorProvider);
        membershipService = new MembershipService(membershipRepository, visitRepository, clientService, actorProvider);
        gymOperationService = new GymOperationService(membershipRepository, visitRepository, clientRepository, userRepository, clientService, actorProvider);

        alice = userService.register("alice", "alicePass1");
        bob = userService.register("bob", "bobPass1");
        admin = userService.ensureAdminUser("admin", "adminPass1");
    }

    @Test
    void testUnauthenticatedAccessRejectedWithoutMutatingState() {
        actorProvider.setActor(new Actor(null, null));
        assertThrows(UnauthorizedException.class, () ->
                clientService.createClient("Anon", "+79990000001", "anon@test.com", LocalDate.of(1990, 1, 1)));
        assertThrows(UnauthorizedException.class, () -> clientService.listClients(null, null));
        assertEquals(0L, clientRepository.count());
    }

    @Test
    void testResourceOwnershipIsolationAndUnchangedStateOnForbidden() {
        actorProvider.setActor(Actor.user(alice.getId()));
        Client aliceClient = clientService.createClient("Alice Smith", "+79991110001", "alice@test.com", LocalDate.of(1995, 3, 10), "L-105");
        assertEquals(alice.getId(), aliceClient.getOwnerId());
        Membership aliceMembership = membershipService.createMembership(
                aliceClient.getId(), MembershipType.VISIT_BASED, LocalDate.now(), 30, 5, BigDecimal.valueOf(2500));
        Visit aliceVisit = gymOperationService.checkIn(aliceMembership.getId(), LocalDate.now().atTime(12, 0), null);

        actorProvider.setActor(Actor.user(bob.getId()));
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
                membershipService.createMembership(aliceClient.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(1000)));
        assertThrows(ForbiddenException.class, () -> membershipService.listMemberships(aliceClient.getId(), null, null));
        assertThrows(ForbiddenException.class, () -> membershipService.getMembership(aliceMembership.getId()));
        assertThrows(ForbiddenException.class, () -> membershipService.cancelMembership(aliceMembership.getId()));
        assertThrows(ForbiddenException.class, () -> membershipService.deleteMembership(aliceMembership.getId()));
        assertThrows(ForbiddenException.class, () -> membershipService.transferMembership(aliceMembership.getId(), bobClient.getId()));
        assertThrows(ForbiddenException.class, () -> gymOperationService.freezeMembership(aliceMembership.getId(), 5, LocalDate.now()));
        assertThrows(ForbiddenException.class, () -> gymOperationService.checkOut(aliceVisit.getId(), LocalDate.now().atTime(13, 0)));
        assertThrows(ForbiddenException.class, () -> gymOperationService.getVisit(aliceVisit.getId()));
        assertThrows(ForbiddenException.class, () -> gymOperationService.listVisits(aliceClient.getId(), null));

        actorProvider.setActor(Actor.user(alice.getId()));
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
        actorProvider.setActor(Actor.user(alice.getId()));
        Client aliceClient = clientService.createClient("Alice", "+79991110011", "alice11@test.com", LocalDate.of(1995, 1, 1));
        Membership giftMembership = membershipService.createMembership(
                aliceClient.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(3000));

        actorProvider.setActor(Actor.user(bob.getId()));
        Client bobClient = clientService.createClient("Bob", "+79992220022", "bob22@test.com", LocalDate.of(1992, 2, 2));

        assertThrows(ForbiddenException.class, () ->
                membershipService.transferMembership(giftMembership.getId(), bobClient.getId()));

        actorProvider.setActor(Actor.user(alice.getId()));
        Membership transferred = membershipService.transferMembership(giftMembership.getId(), bobClient.getId());
        assertEquals(bobClient.getId(), transferred.getClientId());
        assertThrows(ForbiddenException.class, () -> membershipService.getMembership(giftMembership.getId()));

        actorProvider.setActor(Actor.user(bob.getId()));
        assertEquals(1, membershipService.listMemberships(null, null, null).size());
        Visit bobVisit = gymOperationService.checkIn(giftMembership.getId(), LocalDateTime.now(), "L-120");
        assertEquals(bobClient.getId(), bobVisit.getClientId());
    }

    @Test
    void testAdminServiceManagementAndLegacyUnownedDataAdoption() {
        Client legacyClient = clientRepository.save(
                Client.create("Legacy Member", "+79990009988", "legacy@test.com", LocalDate.of(1988, 4, 12)));
        assertNull(legacyClient.getOwnerId());

        actorProvider.setActor(Actor.user(alice.getId()));
        assertTrue(clientService.listClients(null, null).isEmpty());
        assertThrows(ForbiddenException.class, () -> clientService.getClient(legacyClient.getId()));
        assertThrows(ForbiddenException.class, () -> clientService.blockClient(legacyClient.getId()));
        assertThrows(ForbiddenException.class, () -> clientService.assignOwner(legacyClient.getId(), alice.getId()));
        assertThrows(ForbiddenException.class, () -> clientService.seed(5, 1));
        assertThrows(ForbiddenException.class, () -> gymOperationService.getStats());
        assertThrows(ForbiddenException.class, () -> gymOperationService.forceCheckoutActiveVisits(null));

        actorProvider.setActor(Actor.admin(admin.getId()));
        assertEquals(1, clientService.listClients(null, null).size());
        clientService.blockClient(legacyClient.getId());
        assertEquals(ClientStatus.BLOCKED, clientService.getClient(legacyClient.getId()).getStatus());
        clientService.unblockClient(legacyClient.getId());

        clientService.assignOwner(legacyClient.getId(), alice.getId());

        actorProvider.setActor(Actor.user(alice.getId()));
        assertEquals(1, clientService.listClients(null, null).size());
        Membership m = membershipService.createMembership(
                legacyClient.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(3500));
        assertThrows(ForbiddenException.class, () ->
                membershipService.updateMembership(m.getId(), LocalDate.now().plusDays(90), BigDecimal.ZERO));
        gymOperationService.checkIn(m.getId(), LocalDate.now().atTime(12, 0), "L-108");

        actorProvider.setActor(Actor.admin(admin.getId()));
        GymStats beforeClose = gymOperationService.getStats();
        assertEquals(1L, beforeClose.activeVisits());
        assertEquals(1, beforeClose.occupiedLockers());

        int closed = gymOperationService.forceCheckoutActiveVisits(null);
        assertEquals(1, closed);
        assertEquals(0L, gymOperationService.getStats().activeVisits());
    }
}
