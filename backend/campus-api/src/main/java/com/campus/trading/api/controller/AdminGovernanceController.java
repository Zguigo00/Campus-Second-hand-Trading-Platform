package com.campus.trading.api.controller;

import com.campus.trading.api.audit.AdminAudit;
import com.campus.trading.api.security.AuthenticatedUser;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.api.Result;
import com.campus.trading.domain.audit.AuditLogData;
import com.campus.trading.domain.audit.AuditLogService;
import com.campus.trading.domain.reference.AnnouncementEntity;
import com.campus.trading.domain.reference.CategoryEntity;
import com.campus.trading.domain.reference.CollegeEntity;
import com.campus.trading.domain.reference.GovernanceReferenceService;
import com.campus.trading.domain.reference.PickupPointEntity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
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
@RequestMapping("/api/admin")
public class AdminGovernanceController {

    private final GovernanceReferenceService governanceReferenceService;
    private final AuditLogService auditLogService;

    public AdminGovernanceController(
            GovernanceReferenceService governanceReferenceService,
            AuditLogService auditLogService
    ) {
        this.governanceReferenceService = governanceReferenceService;
        this.auditLogService = auditLogService;
    }

    @GetMapping("/audit-logs")
    public Result<PageResult<AuditLogData>> listAuditLogs(
            @RequestParam(name = "action", required = false) String action,
            @RequestParam(name = "targetType", required = false) String targetType,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "20") int size
    ) {
        return Result.ok(auditLogService.listLogs(action, targetType, page, size));
    }

    @GetMapping("/colleges")
    public Result<List<CollegeEntity>> listColleges() {
        return Result.ok(governanceReferenceService.listAllColleges());
    }

    @PostMapping("/colleges")
    @AdminAudit(action = "CREATE_COLLEGE", targetType = "COLLEGE", summary = "新增学院字典")
    public Result<CollegeEntity> createCollege(@Valid @RequestBody CreateCodeNameRequest req) {
        return Result.ok(governanceReferenceService.createCollege(req.code(), req.name(), req.sortOrder()));
    }

    @PatchMapping("/colleges/{id:\\d+}")
    @AdminAudit(action = "TOGGLE_COLLEGE", targetType = "COLLEGE", targetIdParam = "id", summary = "更新学院启用状态")
    public Result<CollegeEntity> toggleCollege(
            @PathVariable("id") Long id,
            @Valid @RequestBody ToggleEnabledRequest req
    ) {
        return Result.ok(governanceReferenceService.toggleCollege(id, req.enabled()));
    }

    @GetMapping("/categories")
    public Result<List<CategoryEntity>> listCategories() {
        return Result.ok(governanceReferenceService.listAllCategories());
    }

    @PostMapping("/categories")
    @AdminAudit(action = "CREATE_CATEGORY", targetType = "CATEGORY", summary = "新增商品分类")
    public Result<CategoryEntity> createCategory(@Valid @RequestBody CreateCodeNameRequest req) {
        return Result.ok(governanceReferenceService.createCategory(req.code(), req.name(), req.sortOrder()));
    }

    @PatchMapping("/categories/{id:\\d+}")
    @AdminAudit(action = "TOGGLE_CATEGORY", targetType = "CATEGORY", targetIdParam = "id", summary = "更新商品分类启用状态")
    public Result<CategoryEntity> toggleCategory(
            @PathVariable("id") Long id,
            @Valid @RequestBody ToggleEnabledRequest req
    ) {
        return Result.ok(governanceReferenceService.toggleCategory(id, req.enabled()));
    }

    @GetMapping("/pickup-points")
    public Result<List<PickupPointEntity>> listPickupPoints() {
        return Result.ok(governanceReferenceService.listAllPickupPoints());
    }

    @PostMapping("/pickup-points")
    @AdminAudit(action = "CREATE_PICKUP_POINT", targetType = "PICKUP_POINT", summary = "新增校内自提点")
    public Result<PickupPointEntity> createPickupPoint(@Valid @RequestBody CreatePickupPointRequest req) {
        return Result.ok(governanceReferenceService.createPickupPoint(
                req.collegeId(), req.name(), req.locationDesc(), req.sortOrder()
        ));
    }

    @PatchMapping("/pickup-points/{id:\\d+}")
    @AdminAudit(action = "TOGGLE_PICKUP_POINT", targetType = "PICKUP_POINT", targetIdParam = "id", summary = "更新自提点启用状态")
    public Result<PickupPointEntity> togglePickupPoint(
            @PathVariable("id") Long id,
            @Valid @RequestBody ToggleEnabledRequest req
    ) {
        return Result.ok(governanceReferenceService.togglePickupPoint(id, req.enabled()));
    }

    @GetMapping("/announcements")
    public Result<List<AnnouncementEntity>> listAnnouncements() {
        return Result.ok(governanceReferenceService.listAllAnnouncements());
    }

    @PostMapping("/announcements")
    @AdminAudit(action = "CREATE_ANNOUNCEMENT", targetType = "ANNOUNCEMENT", summary = "发布校内公告")
    public Result<AnnouncementEntity> createAnnouncement(
            @AuthenticationPrincipal AuthenticatedUser admin,
            @Valid @RequestBody SaveAnnouncementRequest req
    ) {
        return Result.ok(governanceReferenceService.createAnnouncement(
                admin.userId(),
                req.title(),
                req.content(),
                Boolean.TRUE.equals(req.pinned()),
                req.published() == null || req.published()
        ));
    }

    @PutMapping("/announcements/{id:\\d+}")
    @AdminAudit(action = "UPDATE_ANNOUNCEMENT", targetType = "ANNOUNCEMENT", targetIdParam = "id", summary = "修改校内公告")
    public Result<AnnouncementEntity> updateAnnouncement(
            @PathVariable("id") Long id,
            @Valid @RequestBody SaveAnnouncementRequest req
    ) {
        return Result.ok(governanceReferenceService.updateAnnouncement(
                id,
                req.title(),
                req.content(),
                Boolean.TRUE.equals(req.pinned()),
                req.published() == null || req.published()
        ));
    }

    @DeleteMapping("/announcements/{id:\\d+}")
    @AdminAudit(action = "DELETE_ANNOUNCEMENT", targetType = "ANNOUNCEMENT", targetIdParam = "id", summary = "删除校内公告")
    public Result<Void> deleteAnnouncement(@PathVariable("id") Long id) {
        governanceReferenceService.deleteAnnouncement(id);
        return Result.ok();
    }

    public record CreateCodeNameRequest(
            @NotBlank @Size(max = 32) String code,
            @NotBlank @Size(max = 64) String name,
            Integer sortOrder
    ) {
    }

    public record CreatePickupPointRequest(
            Long collegeId,
            @NotBlank @Size(max = 100) String name,
            @Size(max = 255) String locationDesc,
            Integer sortOrder
    ) {
    }

    public record ToggleEnabledRequest(@NotNull Boolean enabled) {
    }

    public record SaveAnnouncementRequest(
            @NotBlank @Size(max = 120) String title,
            @NotBlank @Size(max = 5000) String content,
            Boolean pinned,
            Boolean published
    ) {
    }
}
