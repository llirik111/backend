package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ForbiddenException;
import app.domain.exception.UnauthorizedException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.AppUser;
import app.domain.model.Role;
import app.domain.repository.UserRepository;
import app.storage.InMemoryUserRepository;
import app.storage.TestActorProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class UserServiceTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private TestActorProvider actorProvider;
    private UserService userService;

    @BeforeEach
    void setUp() {
        userRepository = InMemoryUserRepository.create();
        passwordEncoder = new BCryptPasswordEncoder(4);
        actorProvider = new TestActorProvider(new Actor(null, null));
        userService = new UserService(userRepository, passwordEncoder, actorProvider);
    }

    @Test
    void testRegisterNormalizesUsernameHashesPasswordAndEnforcesUniqueness() {
        AppUser registered = userService.register("  Alice_Gym@2026  ", "Secret123!");
        assertNotNull(registered.getId());
        assertEquals("alice_gym@2026", registered.getUsername());
        assertEquals(Role.USER, registered.getRole());
        assertTrue(registered.isEnabled());
        assertNotEquals("Secret123!", registered.getPasswordHash());
        assertTrue(passwordEncoder.matches("Secret123!", registered.getPasswordHash()));

        assertThrows(ConflictException.class, () -> userService.register("ALICE_GYM@2026", "AnotherPass1"));
        assertThrows(ConflictException.class, () -> userService.register(" alice_gym@2026 ", "AnotherPass1"));
        assertEquals(1L, userRepository.count());
    }

    @Test
    void testRegisterValidation() {
        assertThrows(ValidationException.class, () -> userService.register("ab", "Secret123"));
        assertThrows(ValidationException.class, () -> userService.register("   ", "Secret123"));
        assertThrows(ValidationException.class, () -> userService.register("bad user", "Secret123"));
        assertThrows(ValidationException.class, () -> userService.register("valid_user", "12345"));
        assertThrows(ValidationException.class, () -> userService.register("valid_user", "      "));
        assertThrows(ValidationException.class, () -> userService.register("valid_user", "a".repeat(73)));
        assertThrows(ValidationException.class, () -> userService.register("valid_user", "я".repeat(37)));
        assertEquals(0L, userRepository.count());
    }

    @Test
    void testAuthenticateAndLockedUserRejection() {
        AppUser alice = userService.register("alice", "password123");
        AppUser authenticated = userService.authenticate(" ALICE ", "password123");
        assertEquals(alice.getId(), authenticated.getId());

        assertThrows(UnauthorizedException.class, () -> userService.authenticate("alice", "wrongpass"));
        assertThrows(UnauthorizedException.class, () -> userService.authenticate("unknown", "password123"));
        assertThrows(UnauthorizedException.class, () -> userService.authenticate("", "password123"));

        AppUser admin = userService.ensureAdminUser("admin", "admin123");
        actorProvider.setActor(Actor.admin(admin.getId()));
        userService.lockUser(alice.getId());

        assertThrows(UnauthorizedException.class, () -> userService.authenticate("alice", "password123"));

        userService.unlockUser(alice.getId());
        assertEquals(alice.getId(), userService.authenticate("alice", "password123").getId());
    }

    @Test
    void testAdminOperationsDeniedToRegularUserAndSelfProtectionEnforced() {
        AppUser alice = userService.register("alice", "password123");
        AppUser bob = userService.register("bob", "password123");
        AppUser admin = userService.ensureAdminUser("admin", "admin123");

        actorProvider.setActor(Actor.user(alice.getId()));
        assertThrows(ForbiddenException.class, () -> userService.listUsers(null, null));
        assertThrows(ForbiddenException.class, () -> userService.getUser(bob.getId()));
        assertThrows(ForbiddenException.class, () -> userService.changeRole(bob.getId(), Role.ADMIN));
        assertThrows(ForbiddenException.class, () -> userService.lockUser(bob.getId()));
        assertEquals(Role.USER, userRepository.findById(bob.getId()).orElseThrow().getRole());
        assertTrue(userRepository.findById(bob.getId()).orElseThrow().isEnabled());

        actorProvider.setActor(Actor.admin(admin.getId()));
        assertThrows(BusinessRuleException.class, () -> userService.changeRole(admin.getId(), Role.USER));
        assertThrows(BusinessRuleException.class, () -> userService.lockUser(admin.getId()));
        assertEquals(Role.ADMIN, userRepository.findById(admin.getId()).orElseThrow().getRole());
        assertTrue(userRepository.findById(admin.getId()).orElseThrow().isEnabled());

        AppUser promoted = userService.changeRole(bob.getId(), Role.ADMIN);
        assertEquals(Role.ADMIN, promoted.getRole());

        AppUser locked = userService.lockUser(bob.getId());
        assertFalse(locked.isEnabled());
        assertEquals(1, userService.listUsers(null, false).size());
    }
}
