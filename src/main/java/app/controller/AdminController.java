package app.controller;

import app.domain.exception.ValidationException;
import app.domain.model.Role;
import app.domain.service.ClientService;
import app.domain.service.GymOperationService;
import app.domain.service.UserService;
import app.http.dto.AssignOwnerRequest;
import app.http.dto.CheckOutRequest;
import app.http.dto.ClientResponse;
import app.http.dto.GymStatsResponse;
import app.http.dto.RoleUpdateRequest;
import app.http.dto.UserResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final UserService userService;
    private final ClientService clientService;
    private final GymOperationService gymOperationService;

    public AdminController(
            UserService userService,
            ClientService clientService,
            GymOperationService gymOperationService
    ) {
        this.userService = userService;
        this.clientService = clientService;
        this.gymOperationService = gymOperationService;
    }

    @GetMapping("/users")
    public List<UserResponse> listUsers(
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) Boolean enabled
    ) {
        return userService.listUsers(role, enabled).stream().map(UserResponse::fromDomain).toList();
    }

    @GetMapping("/users/{id}")
    public UserResponse getUser(@PathVariable Long id) {
        return UserResponse.fromDomain(userService.getUser(id));
    }

    @PutMapping("/users/{id}/role")
    public UserResponse updateRole(
            @PathVariable Long id,
            @Valid @RequestBody(required = false) RoleUpdateRequest req
    ) {
        if (req == null) throw new ValidationException("Request body must not be null");
        return UserResponse.fromDomain(userService.changeRole(id, req.role()));
    }

    @PostMapping("/users/{id}/lock")
    public UserResponse lockUser(@PathVariable Long id) {
        return UserResponse.fromDomain(userService.lockUser(id));
    }

    @PostMapping("/users/{id}/unlock")
    public UserResponse unlockUser(@PathVariable Long id) {
        return UserResponse.fromDomain(userService.unlockUser(id));
    }

    @PutMapping("/clients/{clientId}/owner")
    public ClientResponse assignClientOwner(
            @PathVariable Long clientId,
            @Valid @RequestBody(required = false) AssignOwnerRequest req
    ) {
        if (req == null) throw new ValidationException("Request body must not be null");
        return ClientResponse.fromDomain(clientService.assignOwner(clientId, req.userId()));
    }

    @GetMapping("/stats")
    public GymStatsResponse stats() {
        return GymStatsResponse.fromDomain(gymOperationService.getStats());
    }

    @PostMapping("/visits/force-checkout")
    public Map<String, Integer> forceCheckout(@RequestBody(required = false) CheckOutRequest req) {
        LocalDateTime exitTime = req != null ? req.exitTime() : null;
        int closed = gymOperationService.forceCheckoutActiveVisits(exitTime);
        return Map.of("closedVisits", closed);
    }
}
