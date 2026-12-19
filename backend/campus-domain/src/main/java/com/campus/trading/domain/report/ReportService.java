package com.campus.trading.domain.report;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.common.text.TextTruncator;
import com.campus.trading.domain.auth.TurnstileVerifier;
import com.campus.trading.domain.governance.AdminModerationService;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.media.MediaUploadService;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.storage.StorageBucketType;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);
    private static final int MAX_EVIDENCE_IMAGES = 4;
    private static final Duration EVIDENCE_URL_TTL = Duration.ofMinutes(5);
    private static final int MAX_PAGE_SIZE = 50;

    private final ReportMapper reportMapper;
    private final ItemMapper itemMapper;
    private final OrderMapper orderMapper;
    private final UserMapper userMapper;
    private final MediaUploadService mediaUploadService;
    private final StorageService storageService;
    private final TurnstileVerifier turnstileVerifier;
    private final DfaSensitiveWordFilter sensitiveWordFilter;
    private final AdminModerationService adminModerationService;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public ReportService(
            ReportMapper reportMapper,
            ItemMapper itemMapper,
            OrderMapper orderMapper,
            UserMapper userMapper,
            MediaUploadService mediaUploadService,
            StorageService storageService,
            TurnstileVerifier turnstileVerifier,
            DfaSensitiveWordFilter sensitiveWordFilter,
            AdminModerationService adminModerationService,
            NotificationService notificationService,
            ObjectMapper objectMapper,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider
    ) {
        this(
                reportMapper, itemMapper, orderMapper, userMapper, mediaUploadService,
                storageService, turnstileVerifier, sensitiveWordFilter, adminModerationService,
                notificationService, objectMapper,
                transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null
        );
    }

    ReportService(
            ReportMapper reportMapper,
            ItemMapper itemMapper,
            OrderMapper orderMapper,
            UserMapper userMapper,
            MediaUploadService mediaUploadService,
            StorageService storageService,
            TurnstileVerifier turnstileVerifier,
            DfaSensitiveWordFilter sensitiveWordFilter,
            AdminModerationService adminModerationService,
            NotificationService notificationService,
            ObjectMapper objectMapper
    ) {
        this(
                reportMapper, itemMapper, orderMapper, userMapper, mediaUploadService,
                storageService, turnstileVerifier, sensitiveWordFilter, adminModerationService,
                notificationService, objectMapper, (TransactionTemplate) null
        );
    }

    ReportService(
            ReportMapper reportMapper,
            ItemMapper itemMapper,
            OrderMapper orderMapper,
            UserMapper userMapper,
            MediaUploadService mediaUploadService,
            StorageService storageService,
            TurnstileVerifier turnstileVerifier,
            DfaSensitiveWordFilter sensitiveWordFilter,
            AdminModerationService adminModerationService,
            NotificationService notificationService,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate
    ) {
        this.reportMapper = reportMapper;
        this.itemMapper = itemMapper;
        this.orderMapper = orderMapper;
        this.userMapper = userMapper;
        this.mediaUploadService = mediaUploadService;
        this.storageService = storageService;
        this.turnstileVerifier = turnstileVerifier;
        this.sensitiveWordFilter = sensitiveWordFilter;
        this.adminModerationService = adminModerationService;
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
    }

    public ReportData submitReport(Long reporterId, SubmitReportCommand cmd, String remoteIp) {
        if (cmd == null || cmd.targetType() == null || cmd.targetId() == null || cmd.targetId() <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "举报目标无效");
        }
        // External Cloudflare Turnstile verification executes strictly OUTSIDE DB transactions
        turnstileVerifier.verify(cmd.turnstileToken(), "report", remoteIp);

        String reason = cmd.reason() != null ? cmd.reason().trim() : "";
        if (reason.isEmpty() || reason.length() > 64) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "举报原因长度须在 1 至 64 字之间");
        }
        String rawDetail = cmd.detail() != null ? cmd.detail().trim() : null;
        final String detail = (rawDetail != null && !rawDetail.isEmpty()) ? rawDetail : null;
        if (detail != null && detail.length() > 500) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "补充说明不能超过 500 字");
        }
        if (sensitiveWordFilter.containsSensitiveWord(reason)
                || (detail != null && sensitiveWordFilter.containsSensitiveWord(detail))) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "举报内容包含敏感词");
        }

        List<String> keys = cmd.evidenceKeys() != null
                ? cmd.evidenceKeys().stream().filter(k -> k != null && !k.isBlank()).map(String::trim).distinct().toList()
                : List.of();
        if (keys.size() > MAX_EVIDENCE_IMAGES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "最多上传 4 张举报凭证截图");
        }

        ReportEntity persisted = executeInTx(() -> persistReport(reporterId, cmd, reason, detail, keys));
        return enrichReports(List.of(persisted)).get(0);
    }

    private ReportEntity persistReport(
            Long reporterId,
            SubmitReportCommand cmd,
            String reason,
            String detail,
            List<String> keys
    ) {
        if (cmd.targetType() == ReportTargetType.ITEM) {
            ItemEntity item = itemMapper.selectById(cmd.targetId());
            if (item == null || item.getStatus() == ItemStatus.REMOVED) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "被举报商品不存在");
            }
            if (reporterId.equals(item.getSellerId())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "不能举报自己发布的商品");
            }
        } else {
            OrderEntity order = orderMapper.selectById(cmd.targetId());
            if (order == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "被举报订单不存在");
            }
            if (!reporterId.equals(order.getBuyerId()) && !reporterId.equals(order.getSellerId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "仅订单双方可提交订单举报");
            }
        }

        if (!keys.isEmpty()) {
            mediaUploadService.validateAndBindKeys(reporterId, StorageBucketType.PRIVATE_EVIDENCE, keys);
        }

        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);
        ReportEntity entity = new ReportEntity();
        entity.setReporterId(reporterId);
        entity.setTargetType(cmd.targetType().name());
        entity.setTargetId(cmd.targetId());
        entity.setReason(reason);
        entity.setDetail(detail);
        entity.setEvidenceKeys(keys.isEmpty() ? null : serializeKeys(keys));
        entity.setStatus(ReportStatus.PENDING.name());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        reportMapper.insert(entity);
        return entity;
    }

    public ReportData getReportDetail(Long requesterId, boolean isAdmin, Long reportId) {
        ReportEntity report = reportMapper.selectById(reportId);
        if (report == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "举报记录不存在");
        }
        if (!isAdmin && !requesterId.equals(report.getReporterId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该举报详情及凭证");
        }
        return enrichReports(List.of(report)).get(0);
    }

    public PageResult<ReportData> listMyReports(Long reporterId, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        Page<ReportEntity> res = reportMapper.selectPage(
                new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<ReportEntity>()
                        .eq(ReportEntity::getReporterId, reporterId)
                        .orderByDesc(ReportEntity::getCreatedAt)
                        .orderByDesc(ReportEntity::getId)
        );
        return new PageResult<>(enrichReports(res.getRecords()), res.getTotal(), safePage, safeSize);
    }

    public PageResult<ReportData> listAdminReports(ReportStatus status, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        LambdaQueryWrapper<ReportEntity> wrapper = new LambdaQueryWrapper<ReportEntity>()
                .orderByDesc(ReportEntity::getCreatedAt)
                .orderByDesc(ReportEntity::getId);
        if (status != null) {
            wrapper.eq(ReportEntity::getStatus, status.name());
        }
        Page<ReportEntity> res = reportMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        return new PageResult<>(enrichReports(res.getRecords()), res.getTotal(), safePage, safeSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public ReportData handleReport(Long adminId, Long reportId, HandleReportCommand cmd) {
        if (cmd == null || cmd.action() == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请选择举报处置方式");
        }
        ReportEntity report = reportMapper.selectById(reportId);
        if (report == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "举报记录不存在");
        }
        if (!ReportStatus.PENDING.name().equals(report.getStatus())) {
            throw new BusinessException(ErrorCode.CONFLICT, "该举报已处理，请勿重复操作");
        }

        ReportTargetType targetType = ReportTargetType.valueOf(report.getTargetType());
        if (cmd.action() == ReportResolutionAction.FORCE_CANCEL_ORDER && targetType != ReportTargetType.ORDER) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "仅订单举报支持强制关闭订单");
        }

        ReportStatus nextStatus = cmd.action() == ReportResolutionAction.DISMISS
                ? ReportStatus.DISMISSED
                : ReportStatus.RESOLVED;
        String note = cmd.resolutionNote() != null && !cmd.resolutionNote().isBlank()
                ? TextTruncator.truncate(cmd.resolutionNote().trim(), 500)
                : defaultNote(cmd.action());
        LocalDateTime now = LocalDateTime.now(OrderService.APP_ZONE);

        int claimed = reportMapper.markHandledConditionally(reportId, nextStatus.name(), adminId, note, now);
        if (claimed != 1) {
            throw new BusinessException(ErrorCode.CONFLICT, "该举报已被其他管理员处理");
        }

        switch (cmd.action()) {
            case DISMISS -> {
                // No enforcement side effect
            }
            case REMOVE_ITEM -> {
                Long itemId = resolveItemId(targetType, report.getTargetId());
                adminModerationService.forceRemoveItem(adminId, itemId, note);
            }
            case BAN_TARGET_USER -> {
                Long targetUserId = resolveTargetOwnerId(targetType, report.getTargetId(), report.getReporterId());
                if (targetUserId == null) {
                    throw new BusinessException(ErrorCode.NOT_FOUND, "无法定位被举报用户");
                }
                adminModerationService.banUser(adminId, targetUserId, note);
            }
            case FORCE_CANCEL_ORDER ->
                    adminModerationService.forceCancelOrderWithFault(adminId, report.getTargetId(), cmd.faultUserId(), note);
        }

        report.setStatus(nextStatus.name());
        report.setHandledBy(adminId);
        report.setResolutionNote(note);
        report.setHandledAt(now);

        notificationService.notifyUserAfterCommitSafely(
                report.getReporterId(),
                NotificationType.SYSTEM,
                "您的举报已处理完毕",
                "举报 #" + reportId + " 处置结果：" + note,
                "REPORT",
                reportId
        );

        return enrichReports(List.of(report)).get(0);
    }

    private <T> T executeInTx(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    private Long resolveItemId(ReportTargetType targetType, Long targetId) {
        if (targetType == ReportTargetType.ITEM) {
            return targetId;
        }
        OrderEntity order = orderMapper.selectById(targetId);
        if (order == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "关联订单不存在");
        }
        return order.getItemId();
    }

    private Long resolveTargetOwnerId(ReportTargetType targetType, Long targetId, Long reporterId) {
        if (targetType == ReportTargetType.ITEM) {
            ItemEntity item = itemMapper.selectById(targetId);
            return item != null ? item.getSellerId() : null;
        }
        OrderEntity order = orderMapper.selectById(targetId);
        if (order == null) {
            return null;
        }
        return reporterId.equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
    }

    private List<ReportData> enrichReports(List<ReportEntity> entities) {
        if (entities == null || entities.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> orderIds = new HashSet<>();

        for (ReportEntity r : entities) {
            userIds.add(r.getReporterId());
            if (ReportTargetType.ITEM.name().equals(r.getTargetType())) {
                itemIds.add(r.getTargetId());
            } else if (ReportTargetType.ORDER.name().equals(r.getTargetType())) {
                orderIds.add(r.getTargetId());
            }
        }

        Map<Long, String> nicknames = new HashMap<>();
        List<UserEntity> users = userMapper.selectByIds(userIds);
        if (users != null) {
            for (UserEntity u : users) {
                nicknames.put(u.getId(), u.getNickname());
            }
        }

        Map<Long, ItemEntity> itemMap = new HashMap<>();
        if (!itemIds.isEmpty()) {
            List<ItemEntity> items = itemMapper.selectByIds(itemIds);
            if (items != null) {
                for (ItemEntity i : items) {
                    itemMap.put(i.getId(), i);
                }
            }
        }

        Map<Long, OrderEntity> orderMap = new HashMap<>();
        if (!orderIds.isEmpty()) {
            List<OrderEntity> orders = orderMapper.selectByIds(orderIds);
            if (orders != null) {
                for (OrderEntity o : orders) {
                    orderMap.put(o.getId(), o);
                }
            }
        }

        List<ReportData> result = new ArrayList<>(entities.size());
        for (ReportEntity r : entities) {
            ReportTargetType type = ReportTargetType.valueOf(r.getTargetType());
            String targetSummary;
            Long targetOwnerId = null;
            if (type == ReportTargetType.ITEM) {
                ItemEntity item = itemMap.get(r.getTargetId());
                targetSummary = item != null ? "商品：" + item.getTitle() : "商品 #" + r.getTargetId();
                targetOwnerId = item != null ? item.getSellerId() : null;
            } else {
                OrderEntity order = orderMap.get(r.getTargetId());
                targetSummary = order != null ? "订单：" + order.getOrderNo() : "订单 #" + r.getTargetId();
                if (order != null) {
                    targetOwnerId = r.getReporterId().equals(order.getBuyerId()) ? order.getSellerId() : order.getBuyerId();
                }
            }

            List<String> signedUrls = new ArrayList<>();
            for (String key : parseKeys(r.getEvidenceKeys())) {
                try {
                    signedUrls.add(storageService.generatePresignedGet(StorageBucketType.PRIVATE_EVIDENCE, key, EVIDENCE_URL_TTL));
                } catch (Exception ex) {
                    log.warn("Skipping invalid evidence key '{}' on report {}: {}", key, r.getId(), ex.getMessage());
                }
            }

            result.add(new ReportData(
                    r.getId(),
                    r.getReporterId(),
                    nicknames.getOrDefault(r.getReporterId(), "用户#" + r.getReporterId()),
                    type,
                    r.getTargetId(),
                    targetSummary,
                    targetOwnerId,
                    r.getReason(),
                    r.getDetail(),
                    signedUrls,
                    ReportStatus.valueOf(r.getStatus()),
                    r.getHandledBy(),
                    r.getResolutionNote(),
                    r.getHandledAt(),
                    r.getCreatedAt()
            ));
        }
        return result;
    }

    private String serializeKeys(List<String> keys) {
        try {
            return objectMapper.writeValueAsString(keys);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "无法保存凭证信息");
        }
    }

    private List<String> parseKeys(String json) {
        if (json == null || json.isBlank()) {
            return Collections.emptyList();
        }
        try {
            List<String> parsed = objectMapper.readValue(json, new TypeReference<>() {});
            return parsed != null ? parsed : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Failed to parse report evidence_keys JSON: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    private String defaultNote(ReportResolutionAction action) {
        return switch (action) {
            case DISMISS -> "经核实暂不构成违规，已忽略该举报";
            case REMOVE_ITEM -> "已核实违规并强制下架涉事商品";
            case BAN_TARGET_USER -> "已核实严重违规并封禁涉事账号";
            case FORCE_CANCEL_ORDER -> "已介入裁决并强制关闭涉事订单";
        };
    }

    public record SubmitReportCommand(
            ReportTargetType targetType,
            Long targetId,
            String reason,
            String detail,
            List<String> evidenceKeys,
            String turnstileToken
    ) {
    }

    public record HandleReportCommand(
            ReportResolutionAction action,
            Long faultUserId,
            String resolutionNote
    ) {
    }
}
