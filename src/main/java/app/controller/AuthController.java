package app.controller;

import app.domain.exception.ValidationException;
import app.domain.model.AppUser;
import app.domain.service.UserService;
import app.http.dto.AuthResponse;
import app.http.dto.LoginRequest;
import app.http.dto.RegisterRequest;
import app.http.dto.UserResponse;
import app.security.TokenService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;
    private final TokenService tokenService;

    public AuthController(UserService userService, TokenService tokenService) {
        this.userService = userService;
        this.tokenService = tokenService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody(required = false) RegisterRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        AppUser user = userService.register(req.username(), req.password());
        return ResponseEntity.created(URI.create("/api/auth/me")).body(UserResponse.fromDomain(user));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody(required = false) LoginRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        AppUser user = userService.authenticate(req.username(), req.password());
        String token = tokenService.issueToken(user);
        return AuthResponse.bearer(token, UserResponse.fromDomain(user));
    }

    @GetMapping("/me")
    public UserResponse me() {
        return UserResponse.fromDomain(userService.getCurrentUser());
    }
}
