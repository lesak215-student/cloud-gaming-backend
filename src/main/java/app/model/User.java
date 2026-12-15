package app.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(name = "subscription_tier", nullable = false)
    private SubscriptionTier subscriptionTier;

    @JsonIgnore
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    public User() {}

    public User(Long id, String name, String email, SubscriptionTier subscriptionTier) {
        this(id, name, email, subscriptionTier, "", Role.USER);
    }

    public User(Long id, String name, String email, SubscriptionTier subscriptionTier, String passwordHash, Role role) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.subscriptionTier = subscriptionTier;
        this.passwordHash = passwordHash;
        this.role = role != null ? role : Role.USER;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public SubscriptionTier getSubscriptionTier() {
        return subscriptionTier;
    }

    public void setSubscriptionTier(SubscriptionTier subscriptionTier) {
        this.subscriptionTier = subscriptionTier;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }

    public int getMaxConcurrentSessions() {
        return subscriptionTier == SubscriptionTier.PREMIUM ? 3 : 1;
    }

    public int getMaxStreamingResolution() {
        return subscriptionTier == SubscriptionTier.PREMIUM ? 2160 : 1080;
    }

    public boolean canPlayGame(Game game) {
        if (subscriptionTier == SubscriptionTier.PREMIUM) {
            return true;
        }
        return game != null && game.getRequiredTier() == SubscriptionTier.BASIC;
    }

    public User withDetails(String newName, String newEmail) {
        return new User(this.id, newName, newEmail, this.subscriptionTier, this.passwordHash, this.role);
    }

    public User withDetails(String newName, String newEmail, SubscriptionTier newTier) {
        return new User(this.id, newName, newEmail, newTier, this.passwordHash, this.role);
    }

    public User withRole(Role newRole) {
        return new User(this.id, this.name, this.email, this.subscriptionTier, this.passwordHash, newRole);
    }

    public User withSubscriptionTier(SubscriptionTier newTier) {
        return new User(this.id, this.name, this.email, newTier, this.passwordHash, this.role);
    }

    public User withPasswordHash(String newPasswordHash) {
        return new User(this.id, this.name, this.email, this.subscriptionTier, newPasswordHash, this.role);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof User that)) return false;
        return id != null && id.equals(that.getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
