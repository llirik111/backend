package app.domain.model;

public record GymStats(
        long totalUsers,
        long totalClients,
        long activeVisits,
        int occupiedLockers,
        int availableLockers
) {
}
