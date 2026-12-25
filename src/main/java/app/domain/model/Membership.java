package app.domain.model;

import app.domain.exception.ConflictException;
import app.domain.exception.ValidationException;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "memberships")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "type", discriminatorType = DiscriminatorType.STRING)
public abstract class Membership {

    public static final int MAX_DURATION_DAYS = 365;
    public static final int MAX_TOTAL_VISITS = 100;
    public static final int MAX_FREEZE_DAYS = 30;
    public static final BigDecimal UNLIMITED_DAILY_RATE = new BigDecimal("150.00");
    public static final BigDecimal DAYTIME_DAILY_RATE = new BigDecimal("100.00");
    public static final BigDecimal SINGLE_VISIT_RATE = new BigDecimal("500.00");
    public static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    protected Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "client_id", nullable = false)
    protected Client client;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", insertable = false, updatable = false)
    protected MembershipType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    protected MembershipStatus status;

    @Column(name = "start_date", nullable = false)
    protected LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    protected LocalDate endDate;

    @Column(name = "frozen_days", nullable = false)
    protected int frozenDays;

    @Column(name = "planned_freeze_days", nullable = false)
    protected int plannedFreezeDays;

    @Column(name = "freeze_start_date")
    protected LocalDate freezeStartDate;

    @Column(name = "price", nullable = false)
    protected BigDecimal price;

    @Column(name = "created_at", nullable = false)
    protected Instant createdAt;

    public Membership() {
    }

    public Membership(Long id) {
        this.id = id;
    }

    public Membership(Long id, Client client, MembershipType type, MembershipStatus status,
                      LocalDate startDate, LocalDate endDate, int frozenDays,
                      LocalDate freezeStartDate, BigDecimal price, Instant createdAt) {
        if (client == null) throw new ValidationException("Client must not be null");
        if (startDate == null || endDate == null) throw new ValidationException("Start and end dates must not be null");
        if (endDate.isBefore(startDate)) throw new ValidationException("End date cannot be before start date");
        BigDecimal validatedPrice = validatePrice(price);
        this.id = id;
        this.client = client;
        this.type = type;
        this.status = status != null ? status : MembershipStatus.ACTIVE;
        this.startDate = startDate;
        this.endDate = endDate;
        this.frozenDays = Math.max(0, frozenDays);
        this.plannedFreezeDays = 0;
        this.freezeStartDate = freezeStartDate;
        this.price = validatedPrice;
        this.createdAt = createdAt != null ? createdAt : Instant.now();
    }

    public Membership(Long id, Long clientId, MembershipType type, MembershipStatus status,
                      LocalDate startDate, LocalDate endDate, int frozenDays,
                      LocalDate freezeStartDate, BigDecimal price, Instant createdAt) {
        this(id, new Client(clientId), type, status, startDate, endDate, frozenDays, freezeStartDate, price, createdAt);
    }

    public abstract void validateCheckIn(LocalDateTime visitTime);
    public abstract void applyCheckIn(LocalDateTime visitTime);
    public abstract void freeze(int days, LocalDate currentDate);
    public abstract void unfreeze(LocalDate currentDate);
    public abstract Integer getTotalVisits();
    public abstract Integer getRemainingVisits();

    public static BigDecimal calculateStandardPrice(MembershipType type, int durationDays, Integer totalVisits) {
        if (type == null) throw new ValidationException("Membership type must not be null");
        validateDurationDays(durationDays);
        return switch (type) {
            case UNLIMITED -> UNLIMITED_DAILY_RATE.multiply(BigDecimal.valueOf(durationDays));
            case DAYTIME -> DAYTIME_DAILY_RATE.multiply(BigDecimal.valueOf(durationDays));
            case VISIT_BASED -> {
                if (totalVisits == null || totalVisits <= 0 || totalVisits > MAX_TOTAL_VISITS) {
                    throw new ValidationException("Total visits must be between 1 and " + MAX_TOTAL_VISITS);
                }
                yield SINGLE_VISIT_RATE.multiply(BigDecimal.valueOf(totalVisits));
            }
        };
    }

    protected static void validateDurationDays(int durationDays) {
        if (durationDays <= 0 || durationDays > MAX_DURATION_DAYS) {
            throw new ValidationException("Duration days must be between 1 and " + MAX_DURATION_DAYS);
        }
    }

    protected static BigDecimal validatePrice(BigDecimal price) {
        if (price == null) return BigDecimal.ZERO;
        if (price.compareTo(BigDecimal.ZERO) < 0) throw new ValidationException("Price cannot be negative");
        if (price.compareTo(MAX_PRICE) > 0) throw new ValidationException("Price exceeds maximum allowed value");
        BigDecimal normalized = price.stripTrailingZeros();
        if (normalized.scale() > 2) throw new ValidationException("Price cannot have more than 2 decimal places");
        return price;
    }

    public void update(LocalDate newEndDate, BigDecimal newPrice, LocalDate today) {
        if (this.status == MembershipStatus.CANCELLED || isExpiredOn(today)) {
            throw new ConflictException("Cannot modify cancelled or expired membership");
        }
        if (newEndDate == null && newPrice == null) {
            throw new ValidationException("At least endDate or price must be provided");
        }
        if (newEndDate != null) {
            if (this.status == MembershipStatus.FROZEN) {
                throw new ConflictException("Cannot change end date while membership is frozen; unfreeze it first");
            }
            if (newEndDate.isBefore(this.startDate)) {
                throw new ValidationException("End date cannot be before start date");
            }
            if (newEndDate.isBefore(today)) {
                throw new ValidationException("End date cannot be in the past");
            }
            if (newEndDate.isAfter(this.startDate.plusDays(MAX_DURATION_DAYS + MAX_FREEZE_DAYS - 1L))) {
                throw new ValidationException("End date exceeds maximum allowed membership duration");
            }
        }
        BigDecimal validatedPrice = newPrice != null ? validatePrice(newPrice) : this.price;
        if (newEndDate != null) {
            this.endDate = newEndDate;
        }
        this.price = validatedPrice;
    }

    public boolean isExpiredOn(LocalDate date) {
        return this.status == MembershipStatus.EXPIRED
                || (this.status != MembershipStatus.CANCELLED && this.endDate.isBefore(date));
    }

    public MembershipStatus getEffectiveStatus(LocalDate date) {
        return isExpiredOn(date) ? MembershipStatus.EXPIRED : this.status;
    }

    public void cancel(LocalDate today) {
        if (this.status == MembershipStatus.CANCELLED) throw new ConflictException("Membership is already cancelled");
        if (isExpiredOn(today)) throw new ConflictException("Cannot cancel an expired membership");
        this.status = MembershipStatus.CANCELLED;
        this.freezeStartDate = null;
        this.plannedFreezeDays = 0;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Client getClient() { return client; }
    public void setClient(Client client) { this.client = client; }
    public Long getClientId() { return client != null ? client.getId() : null; }
    public MembershipType getType() { return type; }
    public MembershipStatus getStatus() { return status; }
    public void setStatus(MembershipStatus status) { this.status = status; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDate() { return endDate; }
    public int getFrozenDays() { return frozenDays; }
    public int getPlannedFreezeDays() { return plannedFreezeDays; }
    public LocalDate getFreezeStartDate() { return freezeStartDate; }
    public BigDecimal getPrice() { return price; }
    public Instant getCreatedAt() { return createdAt; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Membership other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return Membership.class.hashCode();
    }
}
