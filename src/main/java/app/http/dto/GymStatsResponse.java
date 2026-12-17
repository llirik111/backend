package app.http.dto;

import app.domain.model.GymStats;

public record GymStatsResponse(
        long totalUsers,
        long totalClients,
        long activeVisits,
        int occupiedLockers,
        int availableLockers
) {
    public static GymStatsResponse fromDomain(GymStats stats) {
        return new GymStatsResponse(
                stats.totalUsers(),
                stats.totalClients(),
                stats.activeVisits(),
                stats.occupiedLockers(),
                stats.availableLockers()
        );
    }
}
