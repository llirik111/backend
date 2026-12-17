package app.controller;

import app.domain.exception.ValidationException;
import app.domain.model.AppUser;
import app.domain.model.Role;
import app.domain.service.ClientService;
import app.domain.service.GymOperationService;
import app.domain.service.UserService;
import app.http.dto.AuthRequest;
import app.http.dto.CheckOutRequest;
import app.http.dto.ClientResponse;
import app.http.dto.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
public class UserController {

    private final UserService userService;
    private final ClientService clientService;
    private final GymOperationService gymOperationService;

    public UserController(
            UserService userService,
            ClientService clientService,
            GymOperationService gymOperationService
    ) {
        this.userService = userService;
        this.clientService = clientService;
        this.gymOperationService = gymOperationService;
    }

    @PostMapping("/api/auth/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody(required = false) AuthRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        AppUser user = userService.register(req.username(), req.password());
        return ResponseEntity.created(URI.create("/api/auth/me")).body(UserResponse.fromDomain(user));
    }

    @PostMapping("/api/auth/login")
    public UserResponse login(@Valid @RequestBody(required = false) AuthRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        return UserResponse.fromDomain(userService.authenticate(req.username(), req.password()));
    }

    @GetMapping("/api/auth/me")
    public UserResponse me() {
        return UserResponse.fromDomain(userService.getCurrentUser());
    }

    @GetMapping("/api/admin/users")
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> listUsers(
            @RequestParam(required = false) Role role,
            @RequestParam(required = false) Boolean enabled
    ) {
        return userService.listUsers(role, enabled).stream().map(UserResponse::fromDomain).toList();
    }

    @GetMapping("/api/admin/users/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse getUser(@PathVariable Long id) {
        return UserResponse.fromDomain(userService.getUser(id));
    }

    @PutMapping("/api/admin/users/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse updateRole(@PathVariable Long id, @RequestParam Role role) {
        return UserResponse.fromDomain(userService.changeRole(id, role));
    }

    @PostMapping("/api/admin/users/{id}/lock")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse lockUser(@PathVariable Long id) {
        return UserResponse.fromDomain(userService.lockUser(id));
    }

    @PostMapping("/api/admin/users/{id}/unlock")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse unlockUser(@PathVariable Long id) {
        return UserResponse.fromDomain(userService.unlockUser(id));
    }

    @PutMapping("/api/admin/clients/{clientId}/owner")
    @PreAuthorize("hasRole('ADMIN')")
    public ClientResponse assignClientOwner(@PathVariable Long clientId, @RequestParam Long userId) {
        return ClientResponse.fromDomain(clientService.assignOwner(clientId, userId));
    }

    @GetMapping("/api/admin/stats")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Object> stats() {
        return gymOperationService.getStats();
    }

    @PostMapping("/api/admin/visits/force-checkout")
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String, Integer> forceCheckout(@RequestBody(required = false) CheckOutRequest req) {
        LocalDateTime exitTime = req != null ? req.exitTime() : null;
        return Map.of("closedVisits", gymOperationService.forceCheckoutActiveVisits(exitTime));
    }
}
