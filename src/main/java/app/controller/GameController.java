package app.controller;

import app.dto.CreateGameRequest;
import app.dto.GameResponse;
import app.dto.MaintenanceRequest;
import app.dto.UpdateGameRequest;
import app.model.Game;
import app.model.SubscriptionTier;
import app.security.UserPrincipal;
import app.service.GameService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/games")
public class GameController {

    private final GameService gameService;

    public GameController(GameService gameService) {
        this.gameService = gameService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<GameResponse> create(@AuthenticationPrincipal UserPrincipal principal,
                                               @Valid @RequestBody CreateGameRequest request) {
        int maxSlots = request.maxSlots != null ? request.maxSlots : 0;
        Game game = gameService.create(principal, request.title, request.genre, request.requiredTier, maxSlots);
        return ResponseEntity.status(HttpStatus.CREATED).body(GameResponse.from(game));
    }

    @GetMapping
    public List<GameResponse> getAll(@RequestParam(required = false) String genre,
                                     @RequestParam(required = false) SubscriptionTier tier,
                                     @RequestParam(required = false) Boolean hasSlots) {
        return gameService.getAll(genre, tier, hasSlots).stream()
                .map(GameResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public GameResponse getById(@PathVariable Long id) {
        return GameResponse.from(gameService.getById(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public GameResponse update(@AuthenticationPrincipal UserPrincipal principal,
                               @PathVariable Long id,
                               @Valid @RequestBody UpdateGameRequest request) {
        int maxSlots = request.maxSlots != null ? request.maxSlots : 0;
        return GameResponse.from(
                gameService.update(principal, id, request.title, request.genre, request.requiredTier, maxSlots)
        );
    }

    @PostMapping("/{id}/maintenance")
    @PreAuthorize("hasRole('ADMIN')")
    public GameResponse scheduleMaintenance(@AuthenticationPrincipal UserPrincipal principal,
                                            @PathVariable Long id,
                                            @Valid @RequestBody MaintenanceRequest request) {
        return GameResponse.from(
                gameService.scheduleMaintenance(principal, id, request.newMaxSlots, request.reason)
        );
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable Long id) {
        gameService.delete(principal, id);
        return ResponseEntity.noContent().build();
    }
}
