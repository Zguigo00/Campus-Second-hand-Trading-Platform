package com.campus.trading.api.controller;

import com.campus.trading.api.dto.auth.UserProfileResponse;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.auth.AuthService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final AuthService authService;

    public UserController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/me")
    public Result<UserProfileResponse> me(@AuthenticationPrincipal AuthenticatedUser principal) {
        return Result.ok(UserProfileResponse.from(authService.getActiveUser(principal.userId())));
    }
}
