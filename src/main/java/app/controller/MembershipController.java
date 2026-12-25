package app.controller;

import app.domain.exception.ValidationException;
import app.domain.model.Membership;
import app.domain.model.MembershipStatus;
import app.domain.model.MembershipType;
import app.domain.model.Visit;
import app.domain.service.GymOperationService;
import app.domain.service.MembershipService;
import app.http.dto.CheckInRequest;
import app.http.dto.FreezeRequest;
import app.http.dto.MembershipRequest;
import app.http.dto.MembershipResponse;
import app.http.dto.VisitResponse;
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
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@RestController
@RequestMapping("/api/memberships")
public class MembershipController {
    private final MembershipService membershipService;
    private final GymOperationService gymOperationService;
    private final Clock clock;

    public MembershipController(MembershipService membershipService, GymOperationService gymOperationService, Clock clock) {
        this.membershipService = membershipService;
        this.gymOperationService = gymOperationService;
        this.clock = clock;
    }

    @GetMapping
    public List<MembershipResponse> list(@RequestParam(required = false) Long clientId, @RequestParam(required = false) MembershipType type, @RequestParam(required = false) MembershipStatus status) {
        LocalDate today = LocalDate.now(clock);
        return membershipService.listMemberships(clientId, type, status).stream()
                .map(m -> MembershipResponse.fromDomain(m, today))
                .toList();
    }

    @PostMapping
    public ResponseEntity<MembershipResponse> create(@Valid @RequestBody(required = false) MembershipRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        LocalDate today = LocalDate.now(clock);
        LocalDate start = req.startDate() != null ? req.startDate() : today;
        int duration;
        if (req.endDate() != null) {
            long days = ChronoUnit.DAYS.between(start, req.endDate()) + 1L;
            if (days <= 0 || days > Membership.MAX_DURATION_DAYS) {
                throw new ValidationException("Duration days must be between 1 and " + Membership.MAX_DURATION_DAYS);
            }
            if (req.durationDays() != null && req.durationDays() != (int) days) {
                throw new ValidationException("durationDays does not match startDate and endDate");
            }
            duration = (int) days;
        } else {
            duration = req.durationDays() != null ? req.durationDays() : 30;
        }
        Membership m = membershipService.createMembership(req.clientId(), req.type(), start, duration, req.totalVisits(), req.price());
        return ResponseEntity.created(URI.create("/api/memberships/" + m.getId()))
                .body(MembershipResponse.fromDomain(m, today));
    }

    @GetMapping("/{id}")
    public MembershipResponse get(@PathVariable Long id) {
        return MembershipResponse.fromDomain(membershipService.getMembership(id), LocalDate.now(clock));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public MembershipResponse update(@PathVariable Long id, @Valid @RequestBody(required = false) MembershipRequest req) {
        if (req == null) throw new ValidationException("Request body must not be null");
        return MembershipResponse.fromDomain(
                membershipService.updateMembership(id, req.endDate(), req.price()),
                LocalDate.now(clock)
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        membershipService.deleteMembership(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/transfer")
    public MembershipResponse transfer(@PathVariable Long id, @RequestParam Long targetClientId) {
        return MembershipResponse.fromDomain(
                membershipService.transferMembership(id, targetClientId),
                LocalDate.now(clock)
        );
    }

    @PostMapping("/{id}/freeze")
    public MembershipResponse freeze(@PathVariable Long id, @RequestBody(required = false) FreezeRequest req) {
        int days = (req != null && req.days() != null) ? req.days() : 7;
        return MembershipResponse.fromDomain(gymOperationService.freezeMembership(id, days), LocalDate.now(clock));
    }

    @PostMapping("/{id}/unfreeze")
    public MembershipResponse unfreeze(@PathVariable Long id) {
        return MembershipResponse.fromDomain(gymOperationService.unfreezeMembership(id), LocalDate.now(clock));
    }

    @PostMapping("/{id}/check-in")
    public ResponseEntity<VisitResponse> checkIn(@PathVariable Long id, @RequestBody(required = false) CheckInRequest req) {
        String locker = req != null ? req.preferredLocker() : null;
        Visit v = gymOperationService.checkIn(id, locker);
        return ResponseEntity.created(URI.create("/api/visits/" + v.getId())).body(VisitResponse.fromDomain(v));
    }

    @PostMapping("/{id}/cancel")
    public MembershipResponse cancel(@PathVariable Long id) {
        return MembershipResponse.fromDomain(membershipService.cancelMembership(id), LocalDate.now(clock));
    }
}
