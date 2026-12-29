package com.questengine.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

/** An account. Only changed columns are written, so a profile edit cannot put back an old XP total. */
@Entity
@DynamicUpdate
@Table(name = "users")
class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;
    private String email;
    private String username;
    private String passwordHash;
    private String timezone;
    private int dailyBudgetMinutes;
    private int currentStreak;
    private int longestStreak;
    private LocalDate lastActiveDate;
    private int streakFreezes;
    private long totalXp;
    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private Role role;
    /** Only read here: {@link SharingConsent} changes it. */
    @Column(insertable = false, updatable = false)
    private Instant cacheSharingSince;
    @CreationTimestamp
    private Instant createdAt;
    @UpdateTimestamp
    private Instant updatedAt;

    protected User() {
    }

    User(String email, String username, String passwordHash, String timezone, int dailyBudgetMinutes) {
        this.email = email;
        this.username = username;
        this.passwordHash = passwordHash;
        this.timezone = timezone;
        this.dailyBudgetMinutes = dailyBudgetMinutes;
        this.role = Role.USER;
    }

    UUID id() {
        return id;
    }

    String email() {
        return email;
    }

    String username() {
        return username;
    }

    String passwordHash() {
        return passwordHash;
    }

    String timezone() {
        return timezone;
    }

    int dailyBudgetMinutes() {
        return dailyBudgetMinutes;
    }

    int currentStreak() {
        return currentStreak;
    }

    int longestStreak() {
        return longestStreak;
    }

    LocalDate lastActiveDate() {
        return lastActiveDate;
    }

    int streakFreezes() {
        return streakFreezes;
    }

    long totalXp() {
        return totalXp;
    }

    Role role() {
        return role;
    }

    boolean sharesPlans() {
        return cacheSharingSince != null;
    }

    void addXp(int xp) {
        this.totalXp += xp;
    }

    void changeTimezone(String timezone) {
        this.timezone = timezone;
    }

    void changeDailyBudget(int minutes) {
        this.dailyBudgetMinutes = minutes;
    }
}
