package app.domain.model;

import app.domain.exception.BusinessRuleException;
import app.domain.exception.ConflictException;
import app.domain.exception.ValidationException;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Entity
@DiscriminatorValue("UNLIMITED")
public class UnlimitedMembership extends Membership {

    public UnlimitedMembership() {
    }

    public UnlimitedMembership(Long id) {
        super(id);
    }

    public UnlimitedMembership(Long id, Client client, MembershipStatus status,
                               LocalDate startDate, LocalDate endDate, int frozenDays,
                               LocalDate freezeStartDate, BigDecimal price, Instant createdAt) {
        super(id, client, MembershipType.UNLIMITED, status, startDate, endDate, frozenDays, freezeStartDate, price, createdAt);
    }

    public UnlimitedMembership(Long id, Long clientId, MembershipStatus status,
                               LocalDate startDate, LocalDate endDate, int frozenDays,
                               LocalDate freezeStartDate, BigDecimal price, Instant createdAt) {
        super(id, clientId, MembershipType.UNLIMITED, status, startDate, endDate, frozenDays, freezeStartDate, price, createdAt);
    }

    public static UnlimitedMembership create(Client client, LocalDate startDate, int durationDays, BigDecimal price) {
        validateDurationDays(durationDays);
        LocalDate start = startDate != null ? startDate : LocalDate.now();
        return new UnlimitedMembership(null, client, MembershipStatus.ACTIVE, start, start.plusDays(durationDays - 1L), 0, null, price, Instant.now());
    }

    public static UnlimitedMembership create(Long clientId, LocalDate startDate, int durationDays, BigDecimal price) {
        return create(new Client(clientId), startDate, durationDays, price);
    }

    @Override
    public MembershipType getType() {
        return MembershipType.UNLIMITED;
    }

    @Override
    public void validateCheckIn(LocalDateTime visitTime) {
        if (status == MembershipStatus.CANCELLED) throw new BusinessRuleException("Membership is cancelled");
        if (status == MembershipStatus.FROZEN) throw new BusinessRuleException("Membership is frozen and cannot be used for check-in");
        LocalDate visitDate = visitTime.toLocalDate();
        if (isExpiredOn(visitDate)) throw new BusinessRuleException("Membership has expired");
        if (visitDate.isBefore(startDate)) {
            throw new BusinessRuleException("Check-in date is outside membership validity period (" + startDate + " to " + endDate + ")");
        }
    }

    @Override
    public void applyCheckIn(LocalDateTime visitTime) {
        validateCheckIn(visitTime);
    }

    @Override
    public void freeze(int days, LocalDate currentDate) {
        if (isExpiredOn(currentDate)) throw new ConflictException("Cannot freeze an expired membership");
        if (status != MembershipStatus.ACTIVE) throw new ConflictException("Only active membership can be frozen");
        if (days <= 0 || days > MAX_FREEZE_DAYS) {
            throw new ValidationException("Freeze duration must be between 1 and " + MAX_FREEZE_DAYS + " days");
        }
        if (frozenDays + days > MAX_FREEZE_DAYS) {
            throw new BusinessRuleException("Exceeded maximum allowed freeze limit (" + MAX_FREEZE_DAYS + " days total)");
        }
        if (currentDate.isBefore(startDate) || currentDate.isAfter(endDate)) {
            throw new BusinessRuleException("Freeze date is outside membership period");
        }
        this.status = MembershipStatus.FROZEN;
        this.freezeStartDate = currentDate;
        this.plannedFreezeDays = days;
        this.endDate = this.endDate.plusDays(days);
    }

    @Override
    public void unfreeze(LocalDate currentDate) {
        if (status != MembershipStatus.FROZEN) throw new ConflictException("Membership is not currently frozen");
        if (isExpiredOn(currentDate)) throw new ConflictException("Cannot unfreeze an expired membership");
        if (currentDate.isBefore(freezeStartDate)) {
            throw new ValidationException("Unfreeze date cannot be before freeze start date");
        }
        long elapsedDays = ChronoUnit.DAYS.between(freezeStartDate, currentDate);
        int actualFrozenDays = (int) Math.min(this.plannedFreezeDays, elapsedDays);
        int unusedFreezeDays = this.plannedFreezeDays - actualFrozenDays;
        this.endDate = this.endDate.minusDays(unusedFreezeDays);
        this.frozenDays += actualFrozenDays;
        this.status = MembershipStatus.ACTIVE;
        this.freezeStartDate = null;
        this.plannedFreezeDays = 0;
    }

    @Override
    public Integer getTotalVisits() { return null; }

    @Override
    public Integer getRemainingVisits() { return null; }
}
