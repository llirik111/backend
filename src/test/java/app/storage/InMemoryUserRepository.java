package app.storage;

import app.domain.model.AppUser;
import app.domain.model.Role;
import app.domain.repository.UserRepository;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public class InMemoryUserRepository {
    private final Map<Long, AppUser> users = new ConcurrentHashMap<>();
    private final AtomicLong idSequence = new AtomicLong(1);

    public AppUser save(AppUser user) {
        if (user.getId() == null) {
            user.setId(idSequence.getAndIncrement());
        }
        users.put(user.getId(), user);
        return user;
    }

    public AppUser saveAndFlush(AppUser user) {
        return save(user);
    }

    public Optional<AppUser> findById(Long id) {
        if (id == null) return Optional.empty();
        return Optional.ofNullable(users.get(id));
    }

    public Optional<AppUser> findByIdForUpdate(Long id) {
        return findById(id);
    }

    public Optional<AppUser> findByUsername(String username) {
        if (username == null) return Optional.empty();
        String normalized = username.trim().toLowerCase(Locale.ROOT);
        return users.values().stream().filter(u -> normalized.equals(u.getUsername())).findFirst();
    }

    public List<AppUser> findAllByOrderByIdAsc() {
        return users.values().stream().sorted(Comparator.comparing(AppUser::getId)).toList();
    }

    public List<AppUser> findByRoleOrderByIdAsc(Role role) {
        return users.values().stream()
                .filter(u -> u.getRole() == role)
                .sorted(Comparator.comparing(AppUser::getId))
                .toList();
    }

    public List<AppUser> findByEnabledOrderByIdAsc(boolean enabled) {
        return users.values().stream()
                .filter(u -> u.isEnabled() == enabled)
                .sorted(Comparator.comparing(AppUser::getId))
                .toList();
    }

    public List<AppUser> findByRoleAndEnabledOrderByIdAsc(Role role, boolean enabled) {
        return users.values().stream()
                .filter(u -> u.getRole() == role && u.isEnabled() == enabled)
                .sorted(Comparator.comparing(AppUser::getId))
                .toList();
    }

    public List<AppUser> findAll() {
        return new ArrayList<>(users.values());
    }

    public long count() {
        return users.size();
    }

    public static UserRepository create() {
        InMemoryUserRepository target = new InMemoryUserRepository();
        return (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class},
                (proxy, method, args) -> {
                    for (Method m : target.getClass().getMethods()) {
                        if (m.getName().equals(method.getName()) && m.getParameterCount() == method.getParameterCount()) {
                            return m.invoke(target, args);
                        }
                    }
                    throw new UnsupportedOperationException("Unimplemented method in InMemoryUserRepository: " + method.getName());
                }
        );
    }
}
