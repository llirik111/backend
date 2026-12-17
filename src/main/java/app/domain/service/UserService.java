package app.domain.service;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ForbiddenException;
import app.domain.exception.NotFoundException;
import app.domain.exception.UnauthorizedException;
import app.domain.exception.ValidationException;
import app.domain.model.Actor;
import app.domain.model.AppUser;
import app.domain.model.Role;
import app.domain.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Actor.Provider actorProvider;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, Actor.Provider actorProvider) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.actorProvider = actorProvider;
    }

    @Transactional
    public AppUser register(String username, String rawPassword) {
        String normalized = AppUser.validateUsername(username);
        AppUser.validateRawPassword(rawPassword);
        if (userRepository.findByUsername(normalized).isPresent()) {
            throw new ConflictException("User with username '" + normalized + "' already exists");
        }
        AppUser user = AppUser.create(normalized, passwordEncoder.encode(rawPassword), Role.USER);
        return userRepository.saveAndFlush(user);
    }

    @Transactional(readOnly = true)
    public AppUser authenticate(String username, String rawPassword) {
        if (username == null || username.trim().isEmpty() || rawPassword == null || rawPassword.isEmpty()) {
            throw new UnauthorizedException("Invalid username or password");
        }
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        AppUser user = userRepository.findByUsername(normalized)
                .orElseThrow(() -> new UnauthorizedException("Invalid username or password"));
        if (!passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid username or password");
        }
        if (!user.isEnabled()) {
            throw new UnauthorizedException("User account is locked");
        }
        return user;
    }

    @Transactional
    public AppUser ensureAdminUser(String username, String rawPassword) {
        String normalized = AppUser.validateUsername(username);
        AppUser.validateRawPassword(rawPassword);
        return userRepository.findByUsername(normalized).orElseGet(() -> {
            AppUser admin = AppUser.create(normalized, passwordEncoder.encode(rawPassword), Role.ADMIN);
            return userRepository.saveAndFlush(admin);
        });
    }

    @Transactional(readOnly = true)
    public AppUser getCurrentUser() {
        Actor actor = actorProvider.currentActor();
        actor.requireAuthenticated();
        if (actor.userId() == null) {
            throw new NotFoundException("Current user profile does not exist");
        }
        AppUser user = userRepository.findById(actor.userId())
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));
        if (!user.isEnabled()) {
            throw new UnauthorizedException("User account is locked");
        }
        return user;
    }

    @Transactional(readOnly = true)
    public List<AppUser> listUsers(Role role, Boolean enabled) {
        resolveVerifiedAdminActor();
        if (role != null && enabled != null) return userRepository.findByRoleAndEnabledOrderByIdAsc(role, enabled);
        if (role != null) return userRepository.findByRoleOrderByIdAsc(role);
        if (enabled != null) return userRepository.findByEnabledOrderByIdAsc(enabled);
        return userRepository.findAllByOrderByIdAsc();
    }

    @Transactional(readOnly = true)
    public AppUser getUser(Long id) {
        resolveVerifiedAdminActor();
        if (id == null) throw new ValidationException("User id must not be null");
        return userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found with id: " + id));
    }

    @Transactional
    public AppUser changeRole(Long targetUserId, Role newRole) {
        Actor actor = actorProvider.currentActor();
        actor.requireAdmin();
        if (targetUserId == null) throw new ValidationException("User id must not be null");
        if (newRole == null) throw new ValidationException("Role must not be null");
        if (targetUserId.equals(actor.userId())) {
            throw new BusinessRuleException("Administrator cannot change their own role");
        }
        AppUser target = lockTargetAndVerifyActingAdmin(actor, targetUserId);
        target.changeRole(newRole);
        return userRepository.saveAndFlush(target);
    }

    @Transactional
    public AppUser lockUser(Long targetUserId) {
        Actor actor = actorProvider.currentActor();
        actor.requireAdmin();
        if (targetUserId == null) throw new ValidationException("User id must not be null");
        if (targetUserId.equals(actor.userId())) {
            throw new BusinessRuleException("Administrator cannot lock their own account");
        }
        AppUser target = lockTargetAndVerifyActingAdmin(actor, targetUserId);
        target.lock();
        return userRepository.saveAndFlush(target);
    }

    @Transactional
    public AppUser unlockUser(Long targetUserId) {
        Actor actor = resolveVerifiedAdminActor();
        if (targetUserId == null) throw new ValidationException("User id must not be null");
        AppUser target = lockTargetAndVerifyActingAdmin(actor, targetUserId);
        target.unlock();
        return userRepository.saveAndFlush(target);
    }

    private Actor resolveVerifiedAdminActor() {
        Actor actor = actorProvider.currentActor();
        actor.requireAdmin();
        if (actor.userId() != null) {
            AppUser current = userRepository.findById(actor.userId())
                    .orElseThrow(() -> new UnauthorizedException("Authenticated user not found"));
            if (!current.isEnabled()) throw new UnauthorizedException("User account is locked");
            if (current.getRole() != Role.ADMIN) throw new ForbiddenException("Administrator privileges required");
            return new Actor(current.getId(), current.getRole());
        }
        return actor;
    }

    private AppUser lockTargetAndVerifyActingAdmin(Actor actor, Long targetUserId) {
        if (actor.userId() == null || actor.userId().equals(targetUserId)) {
            return userRepository.findByIdForUpdate(targetUserId)
                    .orElseThrow(() -> new NotFoundException("User not found with id: " + targetUserId));
        }
        Long firstId = Math.min(actor.userId(), targetUserId);
        Long secondId = Math.max(actor.userId(), targetUserId);
        AppUser first = userRepository.findByIdForUpdate(firstId).orElse(null);
        AppUser second = userRepository.findByIdForUpdate(secondId).orElse(null);
        AppUser actingAdmin = actor.userId().equals(firstId) ? first : second;
        AppUser target = targetUserId.equals(firstId) ? first : second;
        if (actingAdmin == null) throw new UnauthorizedException("Authenticated user not found");
        if (!actingAdmin.isEnabled()) throw new UnauthorizedException("User account is locked");
        if (actingAdmin.getRole() != Role.ADMIN) throw new ForbiddenException("Administrator privileges required");
        if (target == null) throw new NotFoundException("User not found with id: " + targetUserId);
        return target;
    }
}
