package app.service;

import app.exception.ForbiddenException;
import app.model.Role;
import app.model.SessionStatus;
import app.repository.GameRepository;
import app.repository.GamingSessionRepository;
import app.repository.UserRepository;
import app.security.UserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AdminStatsService {

    private final UserRepository userRepository;
    private final GameRepository gameRepository;
    private final GamingSessionRepository sessionRepository;

    public AdminStatsService(UserRepository userRepository,
                             GameRepository gameRepository,
                             GamingSessionRepository sessionRepository) {
        this.userRepository = userRepository;
        this.gameRepository = gameRepository;
        this.sessionRepository = sessionRepository;
    }

    public PlatformStats getPlatformStats(UserPrincipal actor) {
        if (actor == null || !actor.isAdmin()) {
            throw new ForbiddenException("Administrator privileges are required to view platform statistics");
        }
        long totalUsers = userRepository.count();
        long adminUsers = userRepository.countByRole(Role.ADMIN);
        long regularUsers = userRepository.countByRole(Role.USER);
        long totalGames = gameRepository.count();
        long activeSessions = sessionRepository.countByStatus(SessionStatus.ACTIVE);
        long pausedSessions = sessionRepository.countByStatus(SessionStatus.PAUSED);
        long completedSessions = sessionRepository.countByStatus(SessionStatus.COMPLETED);

        return new PlatformStats(
                totalUsers,
                adminUsers,
                regularUsers,
                totalGames,
                activeSessions,
                pausedSessions,
                completedSessions
        );
    }

    public record PlatformStats(
            long totalUsers,
            long adminUsers,
            long regularUsers,
            long totalGames,
            long activeSessions,
            long pausedSessions,
            long completedSessions
    ) {
    }
}
