package com.campus.trading.api.controller;

import com.campus.trading.api.dto.auth.AuthTokenResponse;
import com.campus.trading.api.dto.auth.LoginRequest;
import com.campus.trading.api.dto.auth.LogoutRequest;
import com.campus.trading.api.dto.auth.RefreshRequest;
import com.campus.trading.api.dto.auth.RegisterRequest;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.auth.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public Result<AuthTokenResponse> register(@Valid @RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        AuthService.AuthTokens tokens = authService.register(
                new AuthService.RegisterCommand(
                        request.studentNo(),
                        request.email(),
                        request.password(),
                        request.nickname(),
                        request.collegeId(),
                        request.major(),
                        request.grade(),
                        request.defaultPickupPointId(),
                        request.turnstileToken()
                ),
                resolveClientIp(httpRequest)
        );
        return Result.ok(AuthTokenResponse.from(tokens));
    }

    @PostMapping("/login")
    public Result<AuthTokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        AuthService.AuthTokens tokens = authService.login(
                request.account(),
                request.password(),
                request.turnstileToken(),
                resolveClientIp(httpRequest)
        );
        return Result.ok(AuthTokenResponse.from(tokens));
    }

    @PostMapping("/refresh")
    public Result<AuthTokenResponse> refresh(@Valid @RequestBody RefreshRequest request) {
        return Result.ok(AuthTokenResponse.from(authService.refresh(request.refreshToken())));
    }

    @PostMapping("/logout")
    public Result<Void> logout(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestBody(required = false) LogoutRequest request
    ) {
        String refreshToken = request != null ? request.refreshToken() : null;
        authService.logout(user.userId(), refreshToken);
        return Result.ok();
    }

    private String resolveClientIp(HttpServletRequest request) {
        String cfIp = request.getHeader("CF-Connecting-IP");
        if (cfIp != null && !cfIp.isBlank()) {
            return cfIp.trim();
        }
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
