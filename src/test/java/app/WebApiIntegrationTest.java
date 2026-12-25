package app;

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

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
public class WebApiIntegrationTest {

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
        userService.ensureAdminUser("admin", "admin123");
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .defaultRequest(get("/").with(httpBasic("admin", "admin123")))
                .build();
    }

    @Test
    void testBadPathVariableMissingParamAndUnsupportedMediaType() throws Exception {
        mockMvc.perform(get("/api/clients/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", not(containsString("java.lang"))));

        mockMvc.perform(get("/api/clients").param("status", "UNKNOWN_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message", not(containsString("app.domain"))));

        mockMvc.perform(post("/api/memberships/1/transfer"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        mockMvc.perform(post("/api/clients")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("plain text"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));

        mockMvc.perform(get("/api/clients")
                        .accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    void testEndToEndHttpFlowWithOpenInViewDisabled() throws Exception {
        mockMvc.perform(post("/api/clients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"HTTP User\",\"phone\":\"+79997778899\",\"email\":\"http@test.com\",\"birthDate\":\"1990-01-01\",\"preferredLocker\":\"L-105\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.preferredLocker").value("L-105"));

        Long clientId = clientRepository.findByEmailIgnoreCase("http@test.com").orElseThrow().getId();

        String todayStr = LocalDate.now().toString();
        mockMvc.perform(post("/api/memberships")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + clientId + ",\"type\":\"UNLIMITED\",\"startDate\":\"" + todayStr + "\",\"endDate\":\"" + todayStr + "\",\"durationDays\":1,\"price\":4000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("UNLIMITED"))
                .andExpect(jsonPath("$.startDate").value(todayStr))
                .andExpect(jsonPath("$.endDate").value(todayStr));

        Long membershipId = membershipRepository.findByClientId(clientId).get(0).getId();

        mockMvc.perform(post("/api/memberships/" + membershipId + "/freeze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FROZEN"));

        mockMvc.perform(delete("/api/clients/" + clientId))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/memberships/" + membershipId + "/unfreeze"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.endDate").value(todayStr));

        mockMvc.perform(post("/api/memberships/" + membershipId + "/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.lockerNumber").value("L-105"));

        Long visitId = visitRepository.findByClientId(clientId).get(0).getId();

        mockMvc.perform(get("/api/visits/" + visitId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(clientId))
                .andExpect(jsonPath("$.membershipId").value(membershipId));

        mockMvc.perform(post("/api/visits/" + visitId + "/check-out"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(get("/api/visits").param("clientId", String.valueOf(clientId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        String extendedDate = LocalDate.now().plusDays(60).toString();
        mockMvc.perform(put("/api/memberships/" + membershipId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endDate\":\"" + extendedDate + "\",\"price\":4500}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.price").value(4500))
                .andExpect(jsonPath("$.clientId").value(clientId));

        mockMvc.perform(post("/api/clients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Target User\",\"phone\":\"+79997778800\",\"email\":\"target@test.com\",\"birthDate\":\"1991-02-02\"}"))
                .andExpect(status().isCreated());
        Long targetClientId = clientRepository.findByEmailIgnoreCase("target@test.com").orElseThrow().getId();

        mockMvc.perform(post("/api/memberships/" + membershipId + "/transfer")
                        .param("targetClientId", String.valueOf(targetClientId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clientId").value(targetClientId));

        mockMvc.perform(get("/api/memberships").param("clientId", String.valueOf(targetClientId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(post("/api/memberships/" + membershipId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.clientId").value(targetClientId));

        mockMvc.perform(post("/api/clients/seed")
                        .param("clients", "5")
                        .param("membershipsPerClient", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seededClients").value(5));

        mockMvc.perform(get("/api/clients/with-memberships"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7));
    }

    @Test
    void testExpiredMembershipHandlingAndSpoofedVisitTimeRejection() throws Exception {
        mockMvc.perform(post("/api/clients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Owner One\",\"phone\":\"+79991000001\",\"email\":\"o1@test.com\",\"birthDate\":\"1990-01-01\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/clients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Owner Two\",\"phone\":\"+79991000002\",\"email\":\"o2@test.com\",\"birthDate\":\"1991-01-01\"}"))
                .andExpect(status().isCreated());

        Long c1 = clientRepository.findByEmailIgnoreCase("o1@test.com").orElseThrow().getId();
        Long c2 = clientRepository.findByEmailIgnoreCase("o2@test.com").orElseThrow().getId();

        mockMvc.perform(post("/api/memberships")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientId\":" + c1 + ",\"type\":\"UNLIMITED\",\"startDate\":\"2020-01-01\",\"durationDays\":30,\"price\":3000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("EXPIRED"));

        Long mId = membershipRepository.findByClientId(c1).get(0).getId();

        mockMvc.perform(post("/api/memberships/" + mId + "/check-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visitTime\":\"2020-01-15T12:00:00\"}"))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(get("/api/memberships").param("status", "EXPIRED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].status").value("EXPIRED"));

        mockMvc.perform(get("/api/memberships").param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(post("/api/memberships/" + mId + "/transfer")
                        .param("targetClientId", String.valueOf(c2)))
                .andExpect(status().isUnprocessableContent());

        mockMvc.perform(put("/api/memberships/" + mId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"endDate\":\"" + LocalDate.now().plusDays(30) + "\",\"price\":3500}"))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/memberships/" + mId + "/freeze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"days\":5}"))
                .andExpect(status().isConflict());
    }
}
