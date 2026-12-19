package com.campus.trading.api.controller;

import com.campus.trading.api.audit.AdminAudit;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.report.ReportData;
import com.campus.trading.domain.report.ReportResolutionAction;
import com.campus.trading.domain.report.ReportService;
import com.campus.trading.domain.report.ReportStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {

    private final ReportService reportService;

    public AdminReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    public Result<PageResult<ReportData>> listAdminReports(
            @RequestParam(name = "status", required = false) ReportStatus status,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return Result.ok(reportService.listAdminReports(status, page, size));
    }

    @PostMapping("/{id:\\d+}/handle")
    @AdminAudit(action = "HANDLE_REPORT", targetType = "REPORT", targetIdParam = "id", summary = "审阅并处置用户举报")
    public Result<ReportData> handleReport(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @PathVariable("id") Long id,
            @Valid @RequestBody HandleReportRequest request
    ) {
        return Result.ok(reportService.handleReport(
                admin.userId(),
                id,
                new ReportService.HandleReportCommand(
                        request.action(),
                        request.faultUserId(),
                        request.resolutionNote()
                )
        ));
    }

    public record HandleReportRequest(
            @NotNull ReportResolutionAction action,
            Long faultUserId,
            @Size(max = 500) String resolutionNote
    ) {
    }
}
