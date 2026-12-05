package com.ticketing.service;

import com.ticketing.dto.LoginRequest;
import com.ticketing.dto.RegisterRequest;
import com.ticketing.dto.TokenResponse;
import com.ticketing.entity.Role;
import com.ticketing.entity.User;
import com.ticketing.exception.ApiException;
import com.ticketing.exception.ErrorCode;
import com.ticketing.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuditService auditService;

    public AuthService(UserRepository users, PasswordEncoder passwordEncoder, JwtService jwtService,
                       AuditService auditService) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.auditService = auditService;
    }

    // Always creates a CUSTOMER. Organizers and admins only come from the seed data.
    @Transactional
    public User register(RegisterRequest request) {
        String email = normalize(request.email());
        // BCrypt only uses the first 72 bytes and the encoder rejects anything longer
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "password: must be at most 72 bytes");
        }
        if (users.existsByEmail(email)) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }

        User user;
        try {
            user = users.saveAndFlush(new User(email, passwordEncoder.encode(request.password()), Role.CUSTOMER));
        } catch (DataIntegrityViolationException e) {
            // same email registered twice at the same moment, the unique constraint caught it
            throw new ApiException(ErrorCode.EMAIL_ALREADY_REGISTERED);
        }
        auditService.log(user.getId(), "USER_REGISTERED", "User", user.getId());
        return user;
    }

    // not @Transactional: the LOGIN_FAILED audit row has to stay even though we throw
    public TokenResponse login(LoginRequest request) {
        User user = users.findByEmail(normalize(request.email())).orElse(null);
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            UUID userId = user == null ? null : user.getId();
            auditService.log(userId, "LOGIN_FAILED", "User", userId);
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }

        user.setLastLoginAt(Instant.now());
        users.save(user);
        auditService.log(user.getId(), "LOGIN_SUCCEEDED", "User", user.getId());
        return tokens(user);
    }

    public TokenResponse refresh(String refreshToken) {
        UUID userId = jwtService.parseRefreshToken(refreshToken);
        // load the user again so the new access token has the current roles
        User user = users.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.INVALID_REFRESH_TOKEN));
        auditService.log(userId, "TOKEN_REFRESHED", "User", userId);
        return tokens(user);
    }

    private TokenResponse tokens(User user) {
        return new TokenResponse(jwtService.createAccessToken(user), jwtService.createRefreshToken(user),
                "Bearer", jwtService.getAccessTtlSeconds());
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
