package app.security;

import app.domain.exception.UnauthorizedException;
import app.domain.model.Actor;
import app.domain.service.CurrentActorProvider;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class SpringSecurityActorProvider implements CurrentActorProvider {

    @Override
    public Actor currentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (auth.getPrincipal() instanceof AppUserPrincipal principal) {
            return principal.toActor();
        }
        boolean isAdmin = auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        if (isAdmin) {
            return Actor.admin(null);
        }
        throw new UnauthorizedException("Authentication is required");
    }
}
