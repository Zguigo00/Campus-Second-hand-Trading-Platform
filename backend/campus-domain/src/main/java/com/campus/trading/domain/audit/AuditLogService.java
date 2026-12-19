package com.campus.trading.domain.audit;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.PageResult;
import com.campus.trading.common.text.TextTruncator;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AuditLogService {

    private static final int MAX_PAGE_SIZE = 50;

    private final AuditLogMapper auditLogMapper;
    private final UserMapper userMapper;

    public AuditLogService(AuditLogMapper auditLogMapper, UserMapper userMapper) {
        this.auditLogMapper = auditLogMapper;
        this.userMapper = userMapper;
    }

    public void record(
            Long operatorId,
            String action,
            String targetType,
            String targetId,
            String summary,
            String clientIp
    ) {
        if (operatorId == null || action == null || targetType == null) {
            return;
        }
        AuditLogEntity entity = new AuditLogEntity();
        entity.setOperatorId(operatorId);
        entity.setAction(TextTruncator.truncate(action, 64));
        entity.setTargetType(TextTruncator.truncate(targetType, 32));
        entity.setTargetId(TextTruncator.truncate(targetId != null ? targetId : "N/A", 64));
        entity.setSummary(TextTruncator.truncate(summary, 500));
        entity.setClientIp(TextTruncator.truncate(clientIp, 64));
        entity.setCreatedAt(LocalDateTime.now(OrderService.APP_ZONE));
        auditLogMapper.insert(entity);
    }

    public PageResult<AuditLogData> listLogs(String action, String targetType, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));

        LambdaQueryWrapper<AuditLogEntity> wrapper = new LambdaQueryWrapper<AuditLogEntity>()
                .orderByDesc(AuditLogEntity::getCreatedAt)
                .orderByDesc(AuditLogEntity::getId);
        if (action != null && !action.isBlank()) {
            wrapper.eq(AuditLogEntity::getAction, action.trim());
        }
        if (targetType != null && !targetType.isBlank()) {
            wrapper.eq(AuditLogEntity::getTargetType, targetType.trim());
        }

        Page<AuditLogEntity> result = auditLogMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        List<AuditLogEntity> rows = result != null && result.getRecords() != null ? result.getRecords() : List.of();
        if (rows.isEmpty()) {
            return new PageResult<>(List.of(), result != null ? result.getTotal() : 0L, safePage, safeSize);
        }

        Set<Long> operatorIds = new HashSet<>();
        for (AuditLogEntity row : rows) {
            operatorIds.add(row.getOperatorId());
        }
        Map<Long, String> nicknames = new HashMap<>();
        List<UserEntity> users = userMapper.selectByIds(operatorIds);
        if (users != null) {
            for (UserEntity u : users) {
                nicknames.put(u.getId(), u.getNickname());
            }
        }

        List<AuditLogData> records = rows.stream()
                .map(row -> new AuditLogData(
                        row.getId(),
                        row.getOperatorId(),
                        nicknames.getOrDefault(row.getOperatorId(), "管理员#" + row.getOperatorId()),
                        row.getAction(),
                        row.getTargetType(),
                        row.getTargetId(),
                        row.getSummary(),
                        row.getClientIp(),
                        row.getCreatedAt()
                ))
                .toList();
        return new PageResult<>(records, result.getTotal(), safePage, safeSize);
    }
}
