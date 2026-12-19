package com.campus.trading.api.controller;

import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.common.ratelimit.RateLimit;
import com.campus.trading.common.ratelimit.RateLimitKeyType;
import com.campus.trading.domain.report.ReportData;
import com.campus.trading.domain.report.ReportService;
import com.campus.trading.domain.report.ReportTargetType;
import com.campus.trading.domain.user.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @PostMapping
    @RateLimit(prefix = "report:submit", keyType = RateLimitKeyType.USER, windowSeconds = 60, maxRequests = 5)
    public Result<ReportData> submitReport(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @Valid @RequestBody SubmitReportRequest request,
            HttpServletRequest httpRequest
    ) {
        ReportData created = reportService.submitReport(
                principal.userId(),
                new ReportService.SubmitReportCommand(
                        request.targetType(),
                        request.targetId(),
                        request.reason(),
                        request.detail(),
                        request.evidenceKeys(),
                        request.turnstileToken()
                ),
                resolveClientIp(httpRequest)
        );
        return Result.ok(created);
    }

    @GetMapping("/mine")
    public Result<PageResult<ReportData>> listMyReports(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "10") int size
    ) {
        return Result.ok(reportService.listMyReports(principal.userId(), page, size));
    }

    @GetMapping("/{id:\\d+}")
    public Result<ReportData> getReportDetail(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable("id") Long id
    ) {
        return Result.ok(reportService.getReportDetail(
                principal.userId(),
                principal.role() == UserRole.ADMIN,
                id
        ));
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

    public record SubmitReportRequest(
            @NotNull ReportTargetType targetType,
            @NotNull @Positive Long targetId,
            @NotBlank @Size(max = 64) String reason,
            @Size(max = 500) String detail,
            @Size(max = 4) List<String> evidenceKeys,
            String turnstileToken
    ) {
    }
}
