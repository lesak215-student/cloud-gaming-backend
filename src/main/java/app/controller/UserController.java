package app.controller;

import app.dto.AdminResetPasswordRequest;
import app.dto.CreateUserRequest;
import app.dto.UpdateRoleRequest;
import app.dto.UpdateSubscriptionRequest;
import app.dto.UpdateUserRequest;
import app.dto.UserResponse;
import app.exception.ForbiddenException;
import app.model.Role;
import app.model.SubscriptionTier;
import app.model.User;
import app.security.UserPrincipal;
import app.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserResponse> create(@AuthenticationPrincipal UserPrincipal principal,
                                               @Valid @RequestBody CreateUserRequest request) {
        Role role = request.role != null ? request.role : Role.USER;
        User user = userService.create(
                principal,
                request.name,
                request.email,
                request.password,
                request.subscriptionTier,
                role
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public List<UserResponse> getAll(@AuthenticationPrincipal UserPrincipal principal,
                                     @RequestParam(required = false) SubscriptionTier tier,
                                     @RequestParam(required = false) Role role) {
        return userService.getAll(principal, tier, role).stream()
                .map(UserResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public UserResponse getById(@AuthenticationPrincipal UserPrincipal principal,
                                @PathVariable Long id) {
        return UserResponse.from(userService.getById(principal, id));
    }

    @PutMapping("/{id}")
    public UserResponse update(@AuthenticationPrincipal UserPrincipal principal,
                               @PathVariable Long id,
                               @Valid @RequestBody UpdateUserRequest request) {
        if (request.subscriptionTier != null) {
            if (principal == null || !principal.isAdmin()) {
                throw new ForbiddenException("Only administrators can change subscription tier");
            }
            return UserResponse.from(
                    userService.update(principal, id, request.name, request.email, request.subscriptionTier)
            );
        }
        return UserResponse.from(userService.updateProfile(principal, id, request.name, request.email));
    }

    @PatchMapping("/{id}/subscription")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse updateSubscription(@AuthenticationPrincipal UserPrincipal principal,
                                           @PathVariable Long id,
                                           @Valid @RequestBody UpdateSubscriptionRequest request) {
        return UserResponse.from(userService.updateSubscriptionTier(principal, id, request.subscriptionTier));
    }

    @PatchMapping("/{id}/role")
    @PreAuthorize("hasRole('ADMIN')")
    public UserResponse updateRole(@AuthenticationPrincipal UserPrincipal principal,
                                   @PathVariable Long id,
                                   @Valid @RequestBody UpdateRoleRequest request) {
        return UserResponse.from(userService.updateRole(principal, id, request.role));
    }

    @PutMapping("/{id}/password")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> resetPassword(@AuthenticationPrincipal UserPrincipal principal,
                                              @PathVariable Long id,
                                              @Valid @RequestBody AdminResetPasswordRequest request) {
        userService.resetPassword(principal, id, request.newPassword);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal UserPrincipal principal,
                                       @PathVariable Long id) {
        userService.delete(principal, id);
        return ResponseEntity.noContent().build();
    }
}
