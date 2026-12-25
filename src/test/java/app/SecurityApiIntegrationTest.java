package app;

import app.domain.model.AppUser;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.Role;
import app.domain.model.UnlimitedMembership;
import app.domain.model.VisitStatus;
import app.domain.repository.ClientRepository;
import app.domain.repository.MembershipRepository;
import app.domain.repository.UserRepository;
import app.domain.repository.VisitRepository;
import app.domain.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
public class SecurityApiIntegrationTest {

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private ClientRepository clientRepository;
    @Autowired
    private MembershipRepository membershipRepository;
    @Autowired
    private VisitRepository visitRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserService userService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        visitRepository.deleteAllInBatch();
        membershipRepository.deleteAllInBatch();
        clientRepository.deleteAllInBatch();
        userRepository.deleteAllInBatch();
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    @Test
    void testRegistrationLoginAuthenticationAndUniqueIdentifier() throws Exception {
        mockMvc.perform(get("/ping"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("pong"));

        mockMvc.perform(get("/api/clients"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"  Alice_User  \",\"password\":\"secret123\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("alice_user"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ALICE_USER\",\"password\":\"otherpass123\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice_user\",\"password\":\"wrongpass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"ALICE_USER\",\"password\":\"secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice_user"));

        mockMvc.perform(get("/api/auth/me")
                        .with(httpBasic("ALICE_USER", "secret123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice_user"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/api/auth/me")
                        .with(httpBasic("alice_user", "wrongpass")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void testUserIsolationTariffEnforcementCrossUserTransferAndAdminOperations() throws Exception {
        AppUser admin = userService.ensureAdminUser("admin", "admin123");
        AppUser alice = userService.register("alice", "alice123");
        AppUser bob = userService.register("bob", "bob12345");

        mockMvc.perform(post("/api/clients")
                        .with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Alice Client\",\"phone\":\"+79990001111\",\"email\":\"alice@gym.com\",\"birthDate\":\"1995-05-05\",\"preferredLocker\":\"L-110\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ownerId").value(alice.getId()));
        Long aliceClientId = clientRepository.findByEmailIgnoreCase("alice@gym.com").orElseThrow().getId();

        mockMvc.perform(post("/api/clients")
                        .with(httpBasic("bob", "bob12345"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Bob Client\",\"phone\":\"+79990002222\",\"email\":\"bob@gym.com\",\"birthDate\":\"1994-04-04\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ownerId").value(bob.getId()));
        Long bobClientId = clientRepository.findByEmailIgnoreCase("bob@gym.com").orElseThrow().getId();

        mockMvc.perform(post("/api/memberships")
                        .with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + aliceClientId + ",\"type\":\"UNLIMITED\",\"durationDays\":30,\"price\":0}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/memberships")
                        .with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + aliceClientId + ",\"type\":\"UNLIMITED\",\"durationDays\":3650}"))
                .andExpect(status().isBadRequest());
        assertTrue(membershipRepository.findByClientId(aliceClientId).isEmpty());

        mockMvc.perform(post("/api/memberships")
                        .with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + aliceClientId + ",\"type\":\"UNLIMITED\",\"durationDays\":30}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.price").value(4500.00));
        Long aliceMembershipId = membershipRepository.findByClientId(aliceClientId).get(0).getId();

        mockMvc.perform(get("/api/clients").with(httpBasic("bob", "bob12345")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(bobClientId));

        mockMvc.perform(get("/api/clients/" + aliceClientId).with(httpBasic("bob", "bob12345")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/api/clients/" + aliceClientId)
                        .with(httpBasic("bob", "bob12345"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Tampered Name\",\"phone\":\"+79990001111\",\"email\":\"alice@gym.com\",\"birthDate\":\"1995-05-05\"}"))
                .andExpect(status().isForbidden());
        assertEquals("Alice Client", clientRepository.findById(aliceClientId).orElseThrow().getFullName());

        mockMvc.perform(delete("/api/clients/" + aliceClientId).with(httpBasic("bob", "bob12345")))
                .andExpect(status().isForbidden());
        assertTrue(clientRepository.existsById(aliceClientId));

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/freeze")
                        .with(httpBasic("bob", "bob12345"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":7}"))
                .andExpect(status().isForbidden());
        assertEquals(MembershipStatus.ACTIVE, membershipRepository.findById(aliceMembershipId).orElseThrow().getStatus());

        mockMvc.perform(post("/api/clients/" + bobClientId + "/block").with(httpBasic("alice", "alice123")))
                .andExpect(status().isForbidden());
        assertEquals(ClientStatus.ACTIVE, clientRepository.findById(bobClientId).orElseThrow().getStatus());

        mockMvc.perform(put("/api/memberships/" + aliceMembershipId)
                        .with(httpBasic("alice", "alice123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\":0}"))
                .andExpect(status().isForbidden());
        assertEquals(0, BigDecimal.valueOf(4500).compareTo(membershipRepository.findById(aliceMembershipId).orElseThrow().getPrice()));

        mockMvc.perform(post("/api/clients/seed").with(httpBasic("alice", "alice123")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/users").with(httpBasic("alice", "alice123")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/transfer")
                        .with(httpBasic("bob", "bob12345"))
                        .param("targetClientId", String.valueOf(bobClientId)))
                .andExpect(status().isForbidden());
        assertEquals(aliceClientId, membershipRepository.findById(aliceMembershipId).orElseThrow().getClientId());

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/transfer")
                        .with(httpBasic("alice", "alice123"))
                        .param("targetClientId", String.valueOf(bobClientId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(bobClientId));

        mockMvc.perform(get("/api/memberships/" + aliceMembershipId).with(httpBasic("alice", "alice123")))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/check-in")
                        .with(httpBasic("bob", "bob12345"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/admin/stats").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").value(3))
                .andExpect(jsonPath("$.totalClients").value(2))
                .andExpect(jsonPath("$.activeVisits").value(1))
                .andExpect(jsonPath("$.occupiedLockers").value(1))
                .andExpect(jsonPath("$.availableLockers").value(99));

        mockMvc.perform(get("/api/admin/users")
                        .with(httpBasic("admin", "admin123"))
                        .param("role", "USER")
                        .param("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/admin/users/" + alice.getId()).with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"));

        mockMvc.perform(put("/api/admin/users/" + alice.getId() + "/role")
                        .with(httpBasic("admin", "admin123"))
                        .param("role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        mockMvc.perform(put("/api/admin/users/" + alice.getId() + "/role")
                        .with(httpBasic("admin", "admin123"))
                        .param("role", "USER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/api/admin/visits/force-checkout")
                        .with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedVisits").value(1));
        assertEquals(VisitStatus.COMPLETED, visitRepository.findByClientId(bobClientId).get(0).getStatus());

        mockMvc.perform(post("/api/admin/users/" + admin.getId() + "/lock").with(httpBasic("admin", "admin123")))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(post("/api/admin/users/" + bob.getId() + "/lock").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/clients").with(httpBasic("bob", "bob12345")))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/admin/users/" + bob.getId() + "/unlock").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(get("/api/clients").with(httpBasic("bob", "bob12345")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void testLegacyUnownedDataPreservedAndOperableUnderNewAccessModel() throws Exception {
        userService.ensureAdminUser("admin", "admin123");
        AppUser legacyUser = userService.register("legacy_user", "legacy123");

        Client preUpgradeClient = clientRepository.saveAndFlush(
                Client.create("Pre-Upgrade Client", "+79995554433", "old_data@gym.com", LocalDate.of(1987, 9, 15), "L-112"));
        Membership preUpgradeMembership = membershipRepository.saveAndFlush(
                UnlimitedMembership.create(preUpgradeClient, LocalDate.now().minusDays(3), 30, BigDecimal.valueOf(4000)));

        mockMvc.perform(get("/api/clients").with(httpBasic("legacy_user", "legacy123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/clients/" + preUpgradeClient.getId()).with(httpBasic("legacy_user", "legacy123")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/clients").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(preUpgradeClient.getId()));

        mockMvc.perform(put("/api/admin/clients/" + preUpgradeClient.getId() + "/owner")
                        .with(httpBasic("admin", "admin123"))
                        .param("userId", String.valueOf(legacyUser.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(legacyUser.getId()));

        mockMvc.perform(get("/api/clients/with-memberships").with(httpBasic("legacy_user", "legacy123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].memberships.length()").value(1));

        mockMvc.perform(post("/api/memberships/" + preUpgradeMembership.getId() + "/check-in")
                        .with(httpBasic("legacy_user", "legacy123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lockerNumber").value("L-112"));
    }

    @Test
    void testConcurrentMultiUserApiRequestsDuplicateRegistrationAndAdminSafety() throws Exception {
        int userCount = 6;
        for (int i = 1; i <= userCount; i++) {
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"conc_user_" + i + "\",\"password\":\"pass12345\"}"))
                    .andExpect(status().isCreated());
        }

        ExecutorService pool = Executors.newFixedThreadPool(userCount);
        CountDownLatch ready = new CountDownLatch(userCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> clientIdFutures = new ArrayList<>();

        try {
            for (int i = 1; i <= userCount; i++) {
                final int idx = i;
                final String username = "conc_user_" + idx;
                Callable<Long> task = () -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);

                    mockMvc.perform(post("/api/clients")
                                    .with(httpBasic(username, "pass12345"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"fullName\":\"User " + idx + "\",\"phone\":\"+799980000" + String.format("%02d", idx) + "\",\"email\":\"conc" + idx + "@gym.com\",\"birthDate\":\"1992-03-03\"}"))
                            .andExpect(status().isCreated());

                    Long clientId = clientRepository.findByEmailIgnoreCase("conc" + idx + "@gym.com").orElseThrow().getId();

                    mockMvc.perform(post("/api/memberships")
                                    .with(httpBasic(username, "pass12345"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"clientId\":" + clientId + ",\"type\":\"VISIT_BASED\",\"totalVisits\":3,\"durationDays\":30}"))
                            .andExpect(status().isCreated());

                    Long membershipId = membershipRepository.findByClientId(clientId).get(0).getId();

                    mockMvc.perform(post("/api/memberships/" + membershipId + "/check-in")
                                    .with(httpBasic(username, "pass12345"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{}"))
                            .andExpect(status().isCreated());

                    return clientId;
                };
                clientIdFutures.add(pool.submit(task));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            List<Long> createdClientIds = new ArrayList<>();
            for (Future<Long> f : clientIdFutures) {
                createdClientIds.add(f.get(15, TimeUnit.SECONDS));
            }

            CountDownLatch attackReady = new CountDownLatch(userCount);
            CountDownLatch attackStart = new CountDownLatch(1);
            List<Future<Void>> attackFutures = new ArrayList<>();
            for (int i = 0; i < userCount; i++) {
                final String attacker = "conc_user_" + (i + 1);
                final Long victimClientId = createdClientIds.get((i + 1) % userCount);
                attackFutures.add(pool.submit(() -> {
                    attackReady.countDown();
                    attackStart.await(5, TimeUnit.SECONDS);
                    mockMvc.perform(put("/api/clients/" + victimClientId)
                                    .with(httpBasic(attacker, "pass12345"))
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"fullName\":\"Hacked\",\"phone\":\"+79997776655\",\"email\":\"hack@gym.com\",\"birthDate\":\"1990-01-01\"}"))
                            .andExpect(status().isForbidden());
                    return null;
                }));
            }
            assertTrue(attackReady.await(5, TimeUnit.SECONDS));
            attackStart.countDown();
            for (Future<Void> f : attackFutures) {
                f.get(15, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(userCount, clientRepository.count());
        assertEquals(userCount, visitRepository.countActiveVisits());
        Set<String> activeLockers = new HashSet<>(visitRepository.findActiveLockers());
        assertEquals(userCount, activeLockers.size());

        ExecutorService regPool = Executors.newFixedThreadPool(userCount);
        CountDownLatch regReady = new CountDownLatch(userCount);
        CountDownLatch regStart = new CountDownLatch(1);
        List<Future<Integer>> regStatuses = new ArrayList<>();
        try {
            for (int i = 0; i < userCount; i++) {
                regStatuses.add(regPool.submit(() -> {
                    regReady.countDown();
                    regStart.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/auth/register")
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"username\":\"race_user\",\"password\":\"pass12345\"}"))
                            .andReturn().getResponse().getStatus();
                }));
            }
            assertTrue(regReady.await(5, TimeUnit.SECONDS));
            regStart.countDown();
            int created = 0;
            int conflicts = 0;
            for (Future<Integer> f : regStatuses) {
                int code = f.get(15, TimeUnit.SECONDS);
                if (code == 201) created++;
                else if (code == 409) conflicts++;
            }
            assertEquals(1, created);
            assertEquals(userCount - 1, conflicts);
        } finally {
            regPool.shutdownNow();
        }

        AppUser admin1 = userService.ensureAdminUser("admin_one", "admin123");
        AppUser admin2 = userService.ensureAdminUser("admin_two", "admin123");
        ExecutorService adminPool = Executors.newFixedThreadPool(2);
        CountDownLatch adminReady = new CountDownLatch(2);
        CountDownLatch adminStart = new CountDownLatch(1);
        try {
            Future<Integer> lock12 = adminPool.submit(() -> {
                adminReady.countDown();
                adminStart.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/admin/users/" + admin2.getId() + "/lock")
                                .with(httpBasic("admin_one", "admin123")))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> lock21 = adminPool.submit(() -> {
                adminReady.countDown();
                adminStart.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/admin/users/" + admin1.getId() + "/lock")
                                .with(httpBasic("admin_two", "admin123")))
                        .andReturn().getResponse().getStatus();
            });
            assertTrue(adminReady.await(5, TimeUnit.SECONDS));
            adminStart.countDown();
            int s12 = lock12.get(15, TimeUnit.SECONDS);
            int s21 = lock21.get(15, TimeUnit.SECONDS);
            assertTrue((s12 == 200 && s21 == 401) || (s12 == 401 && s21 == 200));
        } finally {
            adminPool.shutdownNow();
        }

        long enabledAdmins = userRepository.findAll().stream()
                .filter(u -> u.isEnabled() && u.getRole() == Role.ADMIN)
                .count();
        assertEquals(1L, enabledAdmins);
    }
}
