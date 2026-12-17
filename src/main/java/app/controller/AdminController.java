package app.controller;

import app.dto.PlatformStatsResponse;
import app.security.UserPrincipal;
import app.service.AdminStatsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private final AdminStatsService adminStatsService;

    public AdminController(AdminStatsService adminStatsService) {
        this.adminStatsService = adminStatsService;
    }

    @GetMapping("/stats")
    public PlatformStatsResponse getStats(@AuthenticationPrincipal UserPrincipal principal) {
        return PlatformStatsResponse.from(adminStatsService.getPlatformStats(principal));
    }
}
