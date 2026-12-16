package app.controller;

import app.dto.GamingSessionResponse;
import app.dto.StartSessionRequest;
import app.dto.UpdateSessionRequest;
import app.model.GamingSession;
import app.model.SessionStatus;
import app.security.UserPrincipal;
import app.service.GamingSessionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
@RequestMapping("/sessions")
public class GamingSessionController {

    private final GamingSessionService sessionService;

    public GamingSessionController(GamingSessionService sessionService) {
        this.sessionService = sessionService;
    }

    @PostMapping
    public ResponseEntity<GamingSessionResponse> start(@AuthenticationPrincipal UserPrincipal principal,
                                                       @Valid @RequestBody StartSessionRequest request) {
        GamingSession session = sessionService.start(principal, request.userId, request.gameId, request.resolution);
        return ResponseEntity.status(HttpStatus.CREATED).body(GamingSessionResponse.from(session));
    }

    @GetMapping
    public List<GamingSessionResponse> getAll(@AuthenticationPrincipal UserPrincipal principal,
                                              @RequestParam(required = false) Long userId,
                                              @RequestParam(required = false) Long gameId,
                                              @RequestParam(required = false) SessionStatus status) {
        return sessionService.getAll(principal, userId, gameId, status).stream()
                .map(GamingSessionResponse::from)
                .toList();
    }

    @GetMapping("/detailed")
    public List<GamingSessionResponse> getAllDetailed(@AuthenticationPrincipal UserPrincipal principal) {
        return sessionService.getAllDetailed(principal).stream()
                .map(GamingSessionResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public GamingSessionResponse getById(@AuthenticationPrincipal UserPrincipal principal,
                                         @PathVariable Long id) {
        return GamingSessionResponse.from(sessionService.getById(principal, id));
    }

    @PutMapping("/{id}")
    public GamingSessionResponse update(@AuthenticationPrincipal UserPrincipal principal,
                                        @PathVariable Long id,
                                        @Valid @RequestBody UpdateSessionRequest request) {
        return GamingSessionResponse.from(sessionService.update(principal, id, request.resolution, request.notes));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable Long id) {
        sessionService.delete(principal, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/pause")
    public GamingSessionResponse pause(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable Long id) {
        return GamingSessionResponse.from(sessionService.pause(principal, id));
    }

    @PostMapping("/{id}/resume")
    public GamingSessionResponse resume(@AuthenticationPrincipal UserPrincipal principal,
                                        @PathVariable Long id) {
        return GamingSessionResponse.from(sessionService.resume(principal, id));
    }

    @PostMapping("/{id}/terminate")
    public GamingSessionResponse terminate(@AuthenticationPrincipal UserPrincipal principal,
                                           @PathVariable Long id) {
        return GamingSessionResponse.from(sessionService.terminate(principal, id));
    }
}
