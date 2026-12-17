package app.security;

import app.domain.service.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private final UserService userService;
    private final boolean enabled;
    private final String adminUsername;
    private final String adminPassword;

    public AdminBootstrapInitializer(
            UserService userService,
            @Value("${app.bootstrap.admin.enabled:true}") boolean enabled,
            @Value("${app.bootstrap.admin.username:admin}") String adminUsername,
            @Value("${app.bootstrap.admin.password:admin123}") String adminPassword
    ) {
        this.userService = userService;
        this.enabled = enabled;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (enabled) {
            userService.ensureAdminUser(adminUsername, adminPassword);
        }
    }
}
