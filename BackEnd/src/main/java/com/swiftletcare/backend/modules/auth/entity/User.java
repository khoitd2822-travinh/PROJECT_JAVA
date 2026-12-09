package com.swiftletcare.backend.modules.auth.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "users", uniqueConstraints = {@UniqueConstraint(columnNames = "email")})
@Getter
@Setter
@NoArgsConstructor
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String fullName;
    private String email;
    private String password;

    @Column(name = "telegram_chat_id", unique = true)
    private String telegramChatId;

    @Column(name = "telegram_link_code_hash", unique = true)
    private String telegramLinkCodeHash;

    @Column(name = "telegram_link_code_expires_at")
    private Instant telegramLinkCodeExpiresAt;

    @Column(name = "discord_user_id", unique = true)
    private String discordUserId;

    @Column(name = "discord_link_code_hash", unique = true)
    private String discordLinkCodeHash;

    @Column(name = "discord_link_code_expires_at")
    private Instant discordLinkCodeExpiresAt;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id"))
    private Set<Role> roles = new HashSet<>();

    public User(String fullName, String email, String password) {
        this.fullName = fullName;
        this.email = email;
        this.password = password;
    }
}