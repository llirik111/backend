package app.controller;

import app.domain.exception.ValidationException;
import app.domain.model.Client;
import app.domain.model.ClientStatus;
import app.domain.service.ClientService;
import app.http.dto.ClientRequest;
import app.http.dto.ClientResponse;
import app.http.dto.ClientWithMembershipsResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/clients")
public class ClientController {
    private final ClientService clientService;

    public ClientController(ClientService clientService) {
        this.clientService = clientService;
    }

    @GetMapping
    public List<ClientResponse> list(@RequestParam(required = false) String query, @RequestParam(required = false) ClientStatus status) {
        return clientService.listClients(query, status).stream().map(ClientResponse::fromDomain).toList();
    }

    @GetMapping("/with-memberships")
    public List<ClientWithMembershipsResponse> listWithMemberships() {
        return clientService.listClientsWithMemberships().stream()
                .map(ClientWithMembershipsResponse::fromDomain)
                .toList();
    }

    @PostMapping("/seed")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> seed(
            @RequestParam(defaultValue = "50") int clients,
            @RequestParam(defaultValue = "2") int membershipsPerClient) {
        int count = clientService.seed(clients, membershipsPerClient);
        return ResponseEntity.ok(Map.of("seededClients", count, "membershipsPerClient", membershipsPerClient));
    }

    @PostMapping
    public ResponseEntity<ClientResponse> create(@Valid @RequestBody(required = false) ClientRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        Client client = clientService.createClient(req.fullName(), req.phone(), req.email(), req.birthDate(), req.preferredLocker());
        return ResponseEntity.created(URI.create("/api/clients/" + client.getId())).body(ClientResponse.fromDomain(client));
    }

    @GetMapping("/{id}")
    public ClientResponse get(@PathVariable Long id) {
        return ClientResponse.fromDomain(clientService.getClient(id));
    }

    @PutMapping("/{id}")
    public ClientResponse update(@PathVariable Long id, @Valid @RequestBody(required = false) ClientRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        return ClientResponse.fromDomain(clientService.updateClient(id, req.fullName(), req.phone(), req.email(), req.birthDate(), req.preferredLocker()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        clientService.deleteClient(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/block")
    @PreAuthorize("hasRole('ADMIN')")
    public ClientResponse block(@PathVariable Long id) {
        return ClientResponse.fromDomain(clientService.blockClient(id));
    }

    @PostMapping("/{id}/unblock")
    @PreAuthorize("hasRole('ADMIN')")
    public ClientResponse unblock(@PathVariable Long id) {
        return ClientResponse.fromDomain(clientService.unblockClient(id));
    }
}
