package app.dto;

import app.service.AdminStatsService;

public record PlatformStatsResponse(
        long totalUsers,
        long adminUsers,
        long regularUsers,
        long totalGames,
        long activeSessions,
        long pausedSessions,
        long completedSessions
) {
    public static PlatformStatsResponse from(AdminStatsService.PlatformStats stats) {
        return new PlatformStatsResponse(
                stats.totalUsers(),
                stats.adminUsers(),
                stats.regularUsers(),
                stats.totalGames(),
                stats.activeSessions(),
                stats.pausedSessions(),
                stats.completedSessions()
        );
    }
}
