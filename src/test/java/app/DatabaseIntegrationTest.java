package app;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ValidationException;
import app.domain.model.AppUser;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.Role;
import app.domain.model.UnlimitedMembership;
import app.domain.model.Visit;
import app.domain.model.VisitStatus;
import app.domain.repository.ClientRepository;
import app.domain.repository.MembershipRepository;
import app.domain.repository.UserRepository;
import app.domain.repository.VisitRepository;
import app.domain.service.ClientService;
import app.domain.service.GymOperationService;
import app.domain.service.MembershipService;
import app.domain.service.UserService;
import app.security.AppUserPrincipal;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

public class DatabaseIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private ClientRepository clientRepository;
    @Autowired
    private MembershipRepository membershipRepository;
    @Autowired
    private UserRepository userRepository;
    @MockitoSpyBean
    private VisitRepository visitRepository;
    @Autowired
    private UserService userService;
    @Autowired
    private ClientService clientService;
    @Autowired
    private MembershipService membershipService;
    @Autowired
    private GymOperationService gymOperationService;
    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private Statistics statistics;
    private AppUser adminUser;

    @BeforeEach
    void setUp() {
        reset(visitRepository);
        visitRepository.deleteAllInBatch();
        membershipRepository.deleteAllInBatch();
        clientRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
        adminUser = userService.ensureAdminUser("admin", "admin123");
        authenticateInCurrentThread(adminUser);

        SessionFactory sessionFactory = entityManagerFactory.unwrap(SessionFactory.class);
        statistics = sessionFactory.getStatistics();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private static void authenticateInCurrentThread(AppUser user) {
        AppUserPrincipal principal = AppUserPrincipal.fromDomain(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
        );
    }

    @Test
    void testSaveClientAndRelatedMemberships() {
        Client client = clientRepository.saveAndFlush(Client.create("Sergey Petrov", "+79998887766", "sergey@test.com", LocalDate.of(1985, 5, 20), "L-105"));
        Membership membership = membershipRepository.saveAndFlush(UnlimitedMembership.create(client, LocalDate.now(), 30, BigDecimal.valueOf(3500)));
        assertNotNull(membership.getId());
        assertEquals(client.getId(), membership.getClientId());
        assertEquals(1, membershipRepository.findByClientId(client.getId()).size());
    }

    @Test
    void testCannotReferenceNonExistentClient() {
        Membership membership = UnlimitedMembership.create(new Client(999999L), LocalDate.now(), 30, BigDecimal.valueOf(1000));
        assertThrows(DataIntegrityViolationException.class, () -> membershipRepository.saveAndFlush(membership));
    }

    @Test
    void testCannotDeleteClientWithFrozenMembership() {
        Client client = clientService.createClient("Frozen Owner", "+79991110001", "frozen@test.com", LocalDate.of(1992, 3, 15));
        Membership m = membershipService.createMembership(client.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));
        gymOperationService.freezeMembership(m.getId(), 7);

        assertThrows(ConflictException.class, () -> clientService.deleteClient(client.getId()));
        assertTrue(clientRepository.existsById(client.getId()));
        assertTrue(membershipRepository.existsById(m.getId()));
    }

    @Test
    void testDeleteMembershipPreservesVisitHistory() {
        Client client = clientService.createClient("Visitor", "+79991110002", "visitor@test.com", LocalDate.of(1994, 7, 22));
        Membership m = membershipService.createMembership(client.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));
        Visit v = gymOperationService.checkIn(m.getId(), "L-101");
        gymOperationService.checkOut(v.getId());

        assertThrows(ConflictException.class, () -> membershipService.deleteMembership(m.getId()));
        assertThrows(ConflictException.class, () -> clientService.deleteClient(client.getId()));
        assertTrue(membershipRepository.existsById(m.getId()));
        assertEquals(1, visitRepository.findByClientId(client.getId()).size());
    }

    @Test
    void testSequentialAndInvalidLockerCannotBeOccupiedTwice() {
        Client c1 = clientService.createClient("First", "+79992220001", "first@test.com", LocalDate.of(1991, 1, 10));
        Client c2 = clientService.createClient("Second", "+79992220002", "second@test.com", LocalDate.of(1993, 2, 20));
        Membership m1 = membershipService.createMembership(c1.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));
        Membership m2 = membershipService.createMembership(c2.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));

        Visit v1 = gymOperationService.checkIn(m1.getId(), "L-101");
        assertEquals("L-101", v1.getLockerNumber());

        assertThrows(ConflictException.class, () -> gymOperationService.checkIn(m2.getId(), "L-101"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(m2.getId(), "L-0101"));
        assertThrows(ValidationException.class, () -> gymOperationService.checkIn(m2.getId(), "L-+101"));

        Visit duplicateRaw = Visit.start(c2, m2, LocalDateTime.now(), "L-101");
        assertThrows(DataIntegrityViolationException.class, () -> visitRepository.saveAndFlush(duplicateRaw));
    }

    @Test
    void testMultiEntityCheckInSuccessAndAtomicRollbackOnLockerConflict() {
        Client lockerHolder = clientService.createClient("Holder", "+79993330001", "holder@test.com", LocalDate.of(1995, 8, 12));
        Membership holderMembership = membershipService.createMembership(lockerHolder.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));
        gymOperationService.checkIn(holderMembership.getId(), "L-110");

        Client gymGoer = clientService.createClient("Gym Goer", "+79993330002", "goer@test.com", LocalDate.of(1995, 8, 12), "L-110");
        Membership vbMembership = membershipService.createMembership(gymGoer.getId(), MembershipType.VISIT_BASED, LocalDate.now(), 30, 1, BigDecimal.valueOf(1500));

        assertThrows(ConflictException.class, () -> gymOperationService.checkIn(vbMembership.getId(), null));
        Membership afterRollback = membershipRepository.findById(vbMembership.getId()).orElseThrow();
        assertEquals(1, afterRollback.getRemainingVisits());
        assertEquals(MembershipStatus.ACTIVE, afterRollback.getStatus());
        assertTrue(visitRepository.findByClientId(gymGoer.getId()).isEmpty());

        Visit visit = gymOperationService.checkIn(vbMembership.getId(), "L-111");
        assertEquals("L-111", visit.getLockerNumber());
        assertEquals("L-111", visit.getActiveLocker());
        Membership updated = membershipRepository.findById(vbMembership.getId()).orElseThrow();
        assertEquals(0, updated.getRemainingVisits());
        assertEquals(MembershipStatus.EXPIRED, updated.getStatus());

        Visit completed = gymOperationService.checkOut(visit.getId());
        assertEquals(VisitStatus.COMPLETED, completed.getStatus());
        assertNull(completed.getActiveLocker());
        assertNull(completed.getActiveClientId());
    }

    @Test
    void testMultiEntityCheckInRollbackOnDatabaseWriteFailure() {
        Client client = clientService.createClient("Rollback User", "+79994440001", "rollback@test.com", LocalDate.of(1993, 4, 10), "L-115");
        Membership membership = membershipService.createMembership(client.getId(), MembershipType.VISIT_BASED, LocalDate.now(), 30, 1, BigDecimal.valueOf(1800));

        doThrow(new DataIntegrityViolationException("Simulated DB write failure"))
                .when(visitRepository).saveAndFlush(any(Visit.class));
        try {
            assertThrows(DataIntegrityViolationException.class,
                    () -> gymOperationService.checkIn(membership.getId(), null));
        } finally {
            reset(visitRepository);
        }

        Membership persisted = membershipRepository.findById(membership.getId()).orElseThrow();
        assertEquals(1, persisted.getRemainingVisits());
        assertEquals(MembershipStatus.ACTIVE, persisted.getStatus());
        assertTrue(visitRepository.findByClientId(client.getId()).isEmpty());
    }

    @Test
    void testAvoidNPlusOneOnBulkFetchWithSqlCount() {
        clientService.seed(40, 2);
        statistics.clear();

        List<Client> list = clientService.listClientsWithMemberships();
        long preparedStatements = statistics.getPrepareStatementCount();

        assertEquals(40, list.size());
        int totalMemberships = list.stream().mapToInt(c -> c.getMemberships().size()).sum();
        assertEquals(80, totalMemberships);
        assertEquals(1L, preparedStatements);
    }

    @Test
    void testAvoidNPlusOneOnUserScopedBulkFetchWithSqlCount() {
        AppUser regularUser = userService.register("member_n1", "pass12345");
        authenticateInCurrentThread(regularUser);
        for (int i = 1; i <= 15; i++) {
            Client c = clientService.createClient("Owned " + i, "+7999700" + String.format("%04d", i), "owned" + i + "@test.com", LocalDate.of(1994, 1, 1));
            membershipService.createMembership(c.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, null);
            membershipService.createMembership(c.getId(), MembershipType.DAYTIME, LocalDate.now(), 30, null, null);
        }
        authenticateInCurrentThread(adminUser);
        clientService.seed(10, 2);

        authenticateInCurrentThread(regularUser);
        statistics.clear();
        List<Client> owned = clientService.listClientsWithMemberships();
        long preparedStatements = statistics.getPrepareStatementCount();

        assertEquals(15, owned.size());
        assertEquals(30, owned.stream().mapToInt(c -> c.getMemberships().size()).sum());
        assertEquals(1L, preparedStatements);
    }

    @Test
    void testLockerAutoAllocationAndBulkForceCheckoutAvoidPerClientQueries() {
        for (int i = 1; i <= 30; i++) {
            Client c = clientService.createClient("Auto " + i, "+79995550" + String.format("%03d", i), "auto" + i + "@test.com", LocalDate.of(1990, 1, 1));
            Membership m = membershipService.createMembership(c.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));
            gymOperationService.checkIn(m.getId(), null);
        }
        Client extra = clientService.createClient("Extra", "+79995559999", "extra@test.com", LocalDate.of(1990, 1, 1));
        Membership extraM = membershipService.createMembership(extra.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));

        statistics.clear();
        Visit assigned = gymOperationService.checkIn(extraM.getId(), null);
        long checkInQueries = statistics.getPrepareStatementCount();

        assertEquals("L-131", assigned.getLockerNumber());
        assertTrue(checkInQueries <= 8L, "Expected constant SQL query count for locker allocation, got: " + checkInQueries);

        statistics.clear();
        Map<String, Object> stats = gymOperationService.getStats();
        long statsQueries = statistics.getPrepareStatementCount();
        assertEquals(31L, stats.get("activeVisits"));
        assertEquals(31, stats.get("occupiedLockers"));
        assertEquals(69, stats.get("availableLockers"));
        assertTrue(statsQueries <= 4L, "Expected single snapshot stats queries, got: " + statsQueries);

        statistics.clear();
        int closed = gymOperationService.forceCheckoutActiveVisits();
        long forceCheckoutLoadingQueries = statistics.getQueryExecutionCount();
        assertEquals(31, closed);
        assertTrue(forceCheckoutLoadingQueries <= 3L, "Expected bulk client and visit lock without N+1 queries, got: " + forceCheckoutLoadingQueries);
        assertEquals(0L, gymOperationService.getStats().get("activeVisits"));
    }

    @Test
    void testFilterQueriesRespectNullsAndTypes() {
        Client activeClient = clientService.createClient("Ivan Petrov", "+79996660001", "ivan_petrov@test.com", LocalDate.of(1990, 1, 1));
        Client blockedClient = clientService.createClient("Anna Petrova", "+79996660002", "anna-petrova@test.com", LocalDate.of(1992, 2, 2));
        clientService.blockClient(blockedClient.getId());

        membershipService.createMembership(activeClient.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, BigDecimal.valueOf(3000));
        membershipService.createMembership(activeClient.getId(), MembershipType.DAYTIME, LocalDate.now(), 30, null, BigDecimal.valueOf(2000));

        List<Client> blockedFiltered = clientRepository.findByFilter("petrov", ClientStatus.BLOCKED);
        assertEquals(1, blockedFiltered.size());
        assertEquals(blockedClient.getId(), blockedFiltered.get(0).getId());

        List<Client> underscoreEscaped = clientRepository.findByFilter("_", null);
        assertEquals(1, underscoreEscaped.size());
        assertEquals(activeClient.getId(), underscoreEscaped.get(0).getId());

        List<Membership> unlimitedOnly = membershipRepository.findByFilter(null, MembershipType.UNLIMITED, null);
        assertEquals(1, unlimitedOnly.size());
        assertEquals(MembershipType.UNLIMITED, unlimitedOnly.get(0).getType());

        List<Membership> allMemberships = membershipRepository.findByFilter(null, null, null);
        assertEquals(2, allMemberships.size());
    }

    @Test
    void testFlywayMigrationPreservesExistingDataAcrossV1ToV4() throws Exception {
        String url = POSTGRES.getJdbcUrl();
        String user = POSTGRES.getUsername();
        String pass = POSTGRES.getPassword();
        try (Connection conn = DriverManager.getConnection(url, user, pass);
             Statement st = conn.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS migration_verify CASCADE");
            st.execute("CREATE SCHEMA migration_verify");
        }

        try {
            Flyway v1Flyway = Flyway.configure()
                    .dataSource(url, user, pass)
                    .schemas("migration_verify")
                    .defaultSchema("migration_verify")
                    .locations("classpath:db/migration")
                    .target("1")
                    .load();
            v1Flyway.migrate();

            try (Connection conn = DriverManager.getConnection(url, user, pass);
                 Statement st = conn.createStatement()) {
                st.execute("INSERT INTO migration_verify.clients (full_name, phone, email, birth_date) VALUES ('Legacy Client', '+79990001234', 'legacy@test.com', '1988-05-10')");
                st.execute("INSERT INTO migration_verify.memberships (client_id, type, start_date, end_date, price) VALUES (1, 'UNLIMITED', '2026-01-01', '2026-12-31', 5000.00)");
            }

            Flyway latestFlyway = Flyway.configure()
                    .dataSource(url, user, pass)
                    .schemas("migration_verify")
                    .defaultSchema("migration_verify")
                    .locations("classpath:db/migration")
                    .load();
            latestFlyway.migrate();

            try (Connection conn = DriverManager.getConnection(url, user, pass);
                 Statement st = conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT full_name, preferred_locker, owner_id FROM migration_verify.clients WHERE id = 1")) {
                assertTrue(rs.next());
                assertEquals("Legacy Client", rs.getString("full_name"));
                assertNull(rs.getString("preferred_locker"));
                assertNull(rs.getObject("owner_id"));
                st.execute("INSERT INTO migration_verify.users (username, password_hash, role, enabled) VALUES ('legacy_owner', '$2a$10$hash', '" + Role.USER.name() + "', TRUE)");
                st.execute("UPDATE migration_verify.clients SET owner_id = 1 WHERE id = 1");
                st.execute("INSERT INTO migration_verify.visits (client_id, membership_id, entry_time, locker_number, active_locker, active_client_id) VALUES (1, 1, CURRENT_TIMESTAMP, 'L-101', 'L-101', 1)");
            }
        } finally {
            try (Connection conn = DriverManager.getConnection(url, user, pass);
                 Statement st = conn.createStatement()) {
                st.execute("DROP SCHEMA IF EXISTS migration_verify CASCADE");
            }
        }
    }

    @Test
    void testConcurrentCheckInAndFreezeMaintainConsistentPostLockInvariant() throws Exception {
        AppUser owner = userService.register("concurrent_owner", "pass12345");
        authenticateInCurrentThread(owner);
        Client client = clientService.createClient("Concurrent User", "+79998880001", "concurrent@test.com", LocalDate.of(1991, 6, 15));
        Membership membership = membershipService.createMembership(client.getId(), MembershipType.UNLIMITED, LocalDate.now(), 30, null, null);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger domainRejections = new AtomicInteger(0);

        Callable<Void> checkInTask = () -> {
            authenticateInCurrentThread(owner);
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                gymOperationService.checkIn(membership.getId(), null);
                successes.incrementAndGet();
            } catch (BusinessRuleException | ConflictException ex) {
                domainRejections.incrementAndGet();
            } finally {
                SecurityContextHolder.clearContext();
            }
            return null;
        };

        Callable<Void> freezeTask = () -> {
            authenticateInCurrentThread(owner);
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                gymOperationService.freezeMembership(membership.getId(), 5);
                successes.incrementAndGet();
            } catch (BusinessRuleException | ConflictException ex) {
                domainRejections.incrementAndGet();
            } finally {
                SecurityContextHolder.clearContext();
            }
            return null;
        };

        try {
            Future<Void> f1 = pool.submit(checkInTask);
            Future<Void> f2 = pool.submit(freezeTask);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            f1.get(10, TimeUnit.SECONDS);
            f2.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, successes.get());
        assertEquals(1, domainRejections.get());

        Membership persisted = membershipRepository.findById(membership.getId()).orElseThrow();
        List<Visit> visits = visitRepository.findByClientId(client.getId());
        if (persisted.getStatus() == MembershipStatus.FROZEN) {
            assertTrue(visits.isEmpty());
        } else {
            assertEquals(MembershipStatus.ACTIVE, persisted.getStatus());
            assertEquals(1, visits.size());
        }
    }
}
