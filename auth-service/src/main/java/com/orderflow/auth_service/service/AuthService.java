package com.orderflow.auth_service.service;

import com.orderflow.auth_service.dto.AuthResponse;
import com.orderflow.auth_service.dto.LoginRequest;
import com.orderflow.auth_service.dto.RegisterRequest;
import com.orderflow.auth_service.entity.User;
import com.orderflow.auth_service.enums.Role;
import com.orderflow.auth_service.repository.UserRepository;
import com.orderflow.auth_service.utils.JwtUtil;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;

@Service
@Slf4j
@RequiredArgsConstructor
public class AuthService {

    @Autowired
    UserRepository userRepository;

    private final PasswordEncoder passwordEncoder;

    private final RedisTemplate<String , String > redisTemplate;

    private final JwtUtil jwtUtil;


    public AuthResponse register(@Valid RegisterRequest request) {
        if(userRepository.existsByUsername(request.getUsername()))
        {
            throw  new RuntimeException("Username already taken :"+request.getUsername());
        }
        if(userRepository.existsByEmail(request.getEmail()))
        {
            throw new RuntimeException("Enail already exists : "+request.getEmail());
        }
        User user= User.builder()
                .username(request.getUsername())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .role(Role.USER)
                .enabled(true)
                .createdAt(LocalDateTime.now())
                .build();

        User saved=userRepository.save(user);

        log.info("User registered: {}", saved.getUsername());
        return generateTokenPair(saved);
    }

    private AuthResponse generateTokenPair(User user) {

        String accessToken  = jwtUtil.generateAccessToken(user);
        String refreshToken = jwtUtil.generateRefreshToken(user);

        redisTemplate.opsForValue().set(
                "refresh:" + user.getId(),
                refreshToken,
                Duration.ofMillis(jwtUtil.getRefreshTokenExpiry())
        );

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .accessTokenExpiry(900000L)
                .userId(user.getId())
                .username(user.getUsername())
                .role(user.getRole().name())
                .build();
    }

    public AuthResponse login(@Valid LoginRequest request) {
        User user=userRepository.findByUsername(request.getUsername()).orElseThrow(() ->new RuntimeException("Invalid Credentials"));

        if(!passwordEncoder.matches(request.getPassword(), user.getPassword()))
        {
            throw  new RuntimeException("Invalid Password");
        }
        if(!user.isEnabled())
        {
            throw new RuntimeException("Account Disabled");
        }

        log.info("User logged in :{}",user.getUsername());
        return generateTokenPair(user);
    }

    public AuthResponse refreshToken(String refreshToken) {

        jwtUtil.validateToken(refreshToken);

        String userId = jwtUtil.extractUserId(refreshToken);
        String storedToken = redisTemplate.opsForValue().get("refresh:" + userId);

        if (storedToken == null || !storedToken.equals(refreshToken)) {
            throw new RuntimeException("Refresh token is invalid or has been revoked");
        }

        // Step 3 — issue a new access token only (refresh token stays the same)
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new RuntimeException("User not found"));

        String newAccessToken = jwtUtil.generateAccessToken(user);

        return AuthResponse.builder()
                .accessToken(newAccessToken)
                .refreshToken(refreshToken)   // same refresh token returned
                .tokenType("Bearer")
                .accessTokenExpiry(900000L)
                .userId(user.getId())
                .username(user.getUsername())
                .role(user.getRole().name())
                .build();
    }

    public void logout(String userId) {
        redisTemplate.delete("refresh:"+userId);
        log.info("User logged out, refresh token revoked for userId: {}", userId);
    }
}
