package app;

import app.domain.model.AppUser;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");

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

    private String loginAndExtractToken(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();
        String responseBody = result.getResponse().getContentAsString();
        Matcher matcher = TOKEN_PATTERN.matcher(responseBody);
        assertTrue(matcher.find(), "Token not found in response: " + responseBody);
        return matcher.group(1);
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

        String token = loginAndExtractToken("ALICE_USER", "secret123");

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice_user"))
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(get("/api/auth/me")
                        .with(httpBasic("alice_user", "secret123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice_user"));

        mockMvc.perform(get("/api/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer tampered." + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void testUserIsolationCrossUserTransferAdminOperationsAndImmutableStateOnForbidden() throws Exception {
        AppUser admin = userService.ensureAdminUser("admin", "admin123");
        AppUser alice = userService.register("alice", "alice123");
        AppUser bob = userService.register("bob", "bob12345");

        String aliceToken = loginAndExtractToken("alice", "alice123");
        String bobToken = loginAndExtractToken("bob", "bob12345");
        String adminToken = loginAndExtractToken("admin", "admin123");

        mockMvc.perform(post("/api/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Alice Client\",\"phone\":\"+79990001111\",\"email\":\"alice@gym.com\",\"birthDate\":\"1995-05-05\",\"preferredLocker\":\"L-110\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ownerId").value(alice.getId()));
        Long aliceClientId = clientRepository.findByEmailIgnoreCase("alice@gym.com").orElseThrow().getId();

        mockMvc.perform(post("/api/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Bob Client\",\"phone\":\"+79990002222\",\"email\":\"bob@gym.com\",\"birthDate\":\"1994-04-04\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ownerId").value(bob.getId()));
        Long bobClientId = clientRepository.findByEmailIgnoreCase("bob@gym.com").orElseThrow().getId();

        mockMvc.perform(post("/api/memberships")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + aliceClientId + ",\"type\":\"UNLIMITED\",\"durationDays\":30,\"price\":3500}"))
                .andExpect(status().isCreated());
        Long aliceMembershipId = membershipRepository.findByClientId(aliceClientId).get(0).getId();

        mockMvc.perform(get("/api/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(bobClientId));

        mockMvc.perform(get("/api/clients/" + aliceClientId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mockMvc.perform(put("/api/clients/" + aliceClientId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Tampered Name\",\"phone\":\"+79990001111\",\"email\":\"alice@gym.com\",\"birthDate\":\"1995-05-05\"}"))
                .andExpect(status().isForbidden());
        assertEquals("Alice Client", clientRepository.findById(aliceClientId).orElseThrow().getFullName());

        mockMvc.perform(delete("/api/clients/" + aliceClientId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isForbidden());
        assertTrue(clientRepository.existsById(aliceClientId));

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/freeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":7}"))
                .andExpect(status().isForbidden());
        assertEquals(MembershipStatus.ACTIVE, membershipRepository.findById(aliceMembershipId).orElseThrow().getStatus());

        mockMvc.perform(post("/api/clients/" + bobClientId + "/block")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isForbidden());
        assertEquals(ClientStatus.ACTIVE, clientRepository.findById(bobClientId).orElseThrow().getStatus());

        mockMvc.perform(put("/api/memberships/" + aliceMembershipId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"price\":0}"))
                .andExpect(status().isForbidden());
        assertEquals(0, BigDecimal.valueOf(3500).compareTo(membershipRepository.findById(aliceMembershipId).orElseThrow().getPrice()));

        mockMvc.perform(post("/api/clients/seed")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/transfer")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .param("targetClientId", String.valueOf(bobClientId)))
                .andExpect(status().isForbidden());
        assertEquals(aliceClientId, membershipRepository.findById(aliceMembershipId).orElseThrow().getClientId());

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/transfer")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .param("targetClientId", String.valueOf(bobClientId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(bobClientId));

        mockMvc.perform(get("/api/memberships/" + aliceMembershipId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/memberships/" + aliceMembershipId + "/check-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/admin/stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUsers").value(3))
                .andExpect(jsonPath("$.totalClients").value(2))
                .andExpect(jsonPath("$.activeVisits").value(1));

        mockMvc.perform(get("/api/admin/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("role", "USER")
                        .param("enabled", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/admin/users/" + alice.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"));

        mockMvc.perform(put("/api/admin/users/" + alice.getId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        mockMvc.perform(put("/api/admin/users/" + alice.getId() + "/role")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"USER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("USER"));

        mockMvc.perform(post("/api/admin/visits/force-checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedVisits").value(1));
        assertEquals(VisitStatus.COMPLETED, visitRepository.findByClientId(bobClientId).get(0).getStatus());

        mockMvc.perform(post("/api/admin/users/" + admin.getId() + "/lock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(post("/api/admin/users/" + bob.getId() + "/lock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(get("/api/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/clients")
                        .with(httpBasic("bob", "bob12345")))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/admin/users/" + bob.getId() + "/unlock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(get("/api/clients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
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

        mockMvc.perform(get("/api/clients")
                        .with(httpBasic("legacy_user", "legacy123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/clients/" + preUpgradeClient.getId())
                        .with(httpBasic("legacy_user", "legacy123")))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/clients")
                        .with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(preUpgradeClient.getId()));

        mockMvc.perform(put("/api/admin/clients/" + preUpgradeClient.getId() + "/owner")
                        .with(httpBasic("admin", "admin123"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":" + legacyUser.getId() + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value(legacyUser.getId()));

        mockMvc.perform(get("/api/clients/with-memberships")
                        .with(httpBasic("legacy_user", "legacy123")))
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
    void testConcurrentMultiUserApiRequestsMaintainIsolationAndConsistency() throws Exception {
        int userCount = 8;
        List<String> tokens = new ArrayList<>();
        for (int i = 1; i <= userCount; i++) {
            String username = "conc_user_" + i;
            mockMvc.perform(post("/api/auth/register")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + username + "\",\"password\":\"pass12345\"}"))
                    .andExpect(status().isCreated());
            tokens.add(loginAndExtractToken(username, "pass12345"));
        }

        ExecutorService pool = Executors.newFixedThreadPool(userCount);
        CountDownLatch ready = new CountDownLatch(userCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> clientIdFutures = new ArrayList<>();

        try {
            for (int i = 0; i < userCount; i++) {
                final int idx = i + 1;
                final String token = tokens.get(i);
                Callable<Long> task = () -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);

                    mockMvc.perform(post("/api/clients")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"fullName\":\"User " + idx + "\",\"phone\":\"+799980000" + String.format("%02d", idx) + "\",\"email\":\"conc" + idx + "@gym.com\",\"birthDate\":\"1992-03-03\"}"))
                            .andExpect(status().isCreated());

                    Long clientId = clientRepository.findByEmailIgnoreCase("conc" + idx + "@gym.com").orElseThrow().getId();

                    mockMvc.perform(post("/api/memberships")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"clientId\":" + clientId + ",\"type\":\"VISIT_BASED\",\"totalVisits\":3,\"durationDays\":30,\"price\":2000}"))
                            .andExpect(status().isCreated());

                    Long membershipId = membershipRepository.findByClientId(clientId).get(0).getId();

                    mockMvc.perform(post("/api/memberships/" + membershipId + "/check-in")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{}"))
                            .andExpect(status().isCreated());

                    mockMvc.perform(get("/api/clients")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.length()").value(1));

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
                final String attackerToken = tokens.get(i);
                final Long victimClientId = createdClientIds.get((i + 1) % userCount);
                attackFutures.add(pool.submit(() -> {
                    attackReady.countDown();
                    attackStart.await(5, TimeUnit.SECONDS);
                    mockMvc.perform(put("/api/clients/" + victimClientId)
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + attackerToken)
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
    }

    @Test
    void testConcurrentDuplicateRegistrationAndMutualAdminLockSafety() throws Exception {
        int threads = 6;
        ExecutorService regPool = Executors.newFixedThreadPool(threads);
        CountDownLatch regReady = new CountDownLatch(threads);
        CountDownLatch regStart = new CountDownLatch(1);
        List<Future<Integer>> regStatuses = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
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
            assertEquals(threads - 1, conflicts);
        } finally {
            regPool.shutdownNow();
        }

        AppUser admin1 = userService.ensureAdminUser("admin_one", "admin123");
        AppUser admin2 = userService.ensureAdminUser("admin_two", "admin123");
        String token1 = loginAndExtractToken("admin_one", "admin123");
        String token2 = loginAndExtractToken("admin_two", "admin123");

        ExecutorService adminPool = Executors.newFixedThreadPool(2);
        CountDownLatch adminReady = new CountDownLatch(2);
        CountDownLatch adminStart = new CountDownLatch(1);
        try {
            Future<Integer> lock12 = adminPool.submit(() -> {
                adminReady.countDown();
                adminStart.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/admin/users/" + admin2.getId() + "/lock")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token1))
                        .andReturn().getResponse().getStatus();
            });
            Future<Integer> lock21 = adminPool.submit(() -> {
                adminReady.countDown();
                adminStart.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/admin/users/" + admin1.getId() + "/lock")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token2))
                        .andReturn().getResponse().getStatus();
            });
            assertTrue(adminReady.await(5, TimeUnit.SECONDS));
            adminStart.countDown();
            int status12 = lock12.get(15, TimeUnit.SECONDS);
            int status21 = lock21.get(15, TimeUnit.SECONDS);
            assertTrue((status12 == 200 && status21 == 401) || (status12 == 401 && status21 == 200),
                    "Expected one 200 and one 401, got: " + status12 + " and " + status21);
        } finally {
            adminPool.shutdownNow();
        }

        long enabledAdmins = userRepository.findAll().stream()
                .filter(u -> u.isEnabled() && u.getRole() == app.domain.model.Role.ADMIN)
                .count();
        assertEquals(1L, enabledAdmins);
    }
}
