package app.domain.service;

import app.domain.exception.ConflictException;
import app.domain.exception.NotFoundException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.Membership;
import app.domain.model.UnlimitedMembership;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ClientServiceTest {

    private ClientRepository clientRepository;
    private MembershipRepository membershipRepository;
    private VisitRepository visitRepository;
    private UserRepository userRepository;
    private MutableClock clock;
    private ClientService clientService;
    private GymOperationService gymOperationService;

    @BeforeEach
    void setUp() {
        InMemoryClientRepository rawClients = new InMemoryClientRepository();
        InMemoryVisitRepository rawVisits = new InMemoryVisitRepository();
        rawClients.setActiveClientIdsSupplier(rawVisits::activeClientIds);
        clientRepository = InMemoryClientRepository.create(rawClients);
        membershipRepository = InMemoryMembershipRepository.create();
        visitRepository = InMemoryVisitRepository.create(rawVisits);
        userRepository = InMemoryUserRepository.create();
        clock = MutableClock.atNoonToday();
        Actor.Provider actorProvider = () -> Actor.admin(null);
        clientService = new ClientService(clientRepository, membershipRepository, visitRepository, userRepository, actorProvider);
        gymOperationService = new GymOperationService(membershipRepository, visitRepository, clientRepository, userRepository, clientService, actorProvider, clock);
    }

    @Test
    void testCreateClientSuccessAndDuplicates() {
        Client c = clientService.createClient("Ivan Ivanov", "+79991112233", "Ivan@Test.com", LocalDate.of(1990, 1, 1), "L-105");
        assertNotNull(c.getId());
        assertEquals(ClientStatus.BLOCKED, c.getStatus());
        assertEquals("ivan@test.com", c.getEmail());
        assertEquals("L-105", c.getPreferredLocker());

        assertThrows(ConflictException.class, () ->
                clientService.createClient("Other", " +79991112233 ", "other@test.com", LocalDate.of(1990, 1, 1)));
        assertThrows(ConflictException.class, () ->
                clientService.createClient("Other", "+79990001122", "IVAN@test.com", LocalDate.of(1990, 1, 1)));
    }

    @Test
    void testCreateClientValidation() {
        assertThrows(ValidationException.class, () ->
                clientService.createClient(" ", "+79991112233", "a@b.com", LocalDate.of(1990, 1, 1)));
        assertThrows(ValidationException.class, () ->
                clientService.createClient("Name", "+79991112233", "not-email", LocalDate.of(1990, 1, 1)));
        assertThrows(ValidationException.class, () ->
                clientService.createClient("Name", "+79991112233", "a@b.com", LocalDate.now().plusDays(1)));
        assertThrows(ValidationException.class, () ->
                clientService.createClient("Name", "+79991112233", "a@b.com", LocalDate.of(1990, 1, 1), "L-999"));
        assertThrows(ValidationException.class, () ->
                clientService.createClient("Name", "+79991112233", "a@b.com", LocalDate.of(1990, 1, 1), "L-0101"));
    }

    @Test
    void testUpdateClientSuccessAndAtomicRollback() {
        Client c = clientService.createClient("Ivan Ivanov", "+79991112233", "ivan@test.com", LocalDate.of(1990, 1, 1), "L-105");
        Client keptLocker = clientService.updateClient(c.getId(), "Ivan Mid", "+79991112233", "ivan@test.com", LocalDate.of(1990, 1, 1));
        assertEquals("L-105", keptLocker.getPreferredLocker());

        Client updated = clientService.updateClient(c.getId(), "Ivan Petrov", "+79991112233", "petrov@test.com", LocalDate.of(1990, 1, 1), " ");
        assertEquals("Ivan Petrov", updated.getFullName());
        assertNull(updated.getPreferredLocker());

        assertThrows(ValidationException.class, () ->
                clientService.updateClient(c.getId(), "New Name", "+79991112233", "invalid-email", LocalDate.of(1990, 1, 1), "L-106"));
        assertThrows(ValidationException.class, () ->
                clientService.updateClient(c.getId(), "New Name", "+79991112233", "petrov@test.com", LocalDate.of(1990, 1, 1), "L-+101"));
        Client unchanged = clientService.getClient(c.getId());
        assertEquals("Ivan Petrov", unchanged.getFullName());
    }

    @Test
    void testBlockAndUnblockTransitions() {
        Client c = clientService.createClient("Ivan Ivanov", "+79991112233", "ivan@test.com", LocalDate.of(1990, 1, 1));
        clientService.blockClient(c.getId());
        assertEquals(ClientStatus.BLOCKED, clientService.getClient(c.getId()).getStatus());

        clientService.unblockClient(c.getId());
        assertEquals(ClientStatus.ACTIVE, clientService.getClient(c.getId()).getStatus());
    }

    @Test
    void testDeleteClientSuccessAndConflicts() {
        Client clean = clientService.createClient("Clean User", "+79990001111", "clean@test.com", LocalDate.of(1991, 1, 1));
        clientService.deleteClient(clean.getId());
        assertThrows(NotFoundException.class, () -> clientService.getClient(clean.getId()));

        LocalDate today = LocalDate.now(clock);
        Client c = clientService.createClient("Ivan Ivanov", "+79991112233", "ivan@test.com", LocalDate.of(1990, 1, 1));
        Membership m = membershipRepository.save(UnlimitedMembership.create(c, today, 30, BigDecimal.valueOf(1000)));
        assertThrows(ConflictException.class, () -> clientService.deleteClient(c.getId()));

        gymOperationService.freezeMembership(m.getId(), 5);
        assertThrows(ConflictException.class, () -> clientService.deleteClient(c.getId()));

        clock.advanceDays(1);
        gymOperationService.unfreezeMembership(m.getId());

        Visit visit = visitRepository.save(Visit.start(c, m, LocalDateTime.now(clock), "L-101"));
        assertThrows(ConflictException.class, () -> clientService.deleteClient(c.getId()));

        visit.complete(LocalDateTime.now(clock).plusHours(1));
        m.cancel(LocalDate.now(clock));
        assertThrows(ConflictException.class, () -> clientService.deleteClient(c.getId()));
    }

    @Test
    void testGetAndListFiltering() {
        Client c1 = clientService.createClient("Ivan Ivanov", "+79991112233", "ivan@test.com", LocalDate.of(1990, 1, 1));
        Client c2 = clientService.createClient("Anna Petrova", "+79994445566", "anna_petrova@test.com", LocalDate.of(1995, 5, 5));
        clientService.createClient("Sergey Petrov", "+79995556677", "sergey_petrov@test.com", LocalDate.of(1992, 6, 6));
        clientService.blockClient(c2.getId());

        assertEquals(c1.getId(), clientService.getClient(c1.getId()).getId());
        assertThrows(NotFoundException.class, () -> clientService.getClient(999L));

        List<Client> queryResult = clientService.listClients("petrova", null);
        assertEquals(1, queryResult.size());
        assertEquals("Anna Petrova", queryResult.get(0).getFullName());

        List<Client> blockedPetrov = clientService.listClients("petrov", ClientStatus.BLOCKED);
        assertEquals(1, blockedPetrov.size());
        assertEquals("Anna Petrova", blockedPetrov.get(0).getFullName());

        List<Client> activeOnly = clientService.listClients(null, ClientStatus.ACTIVE);
        assertEquals(2, activeOnly.size());
    }
}
