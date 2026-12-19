package com.campus.trading.domain.report;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.auth.TurnstileVerifier;
import com.campus.trading.domain.governance.AdminModerationService;
import com.campus.trading.domain.governance.BanCascadeResult;
import com.campus.trading.domain.item.ItemEntity;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.item.ItemStatus;
import com.campus.trading.domain.media.MediaUploadService;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.storage.StorageBucketType;
import com.campus.trading.domain.storage.StorageService;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    @Mock
    private ReportMapper reportMapper;
    @Mock
    private ItemMapper itemMapper;
    @Mock
    private OrderMapper orderMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private MediaUploadService mediaUploadService;
    @Mock
    private StorageService storageService;
    @Mock
    private TurnstileVerifier turnstileVerifier;
    @Mock
    private AdminModerationService adminModerationService;
    @Mock
    private NotificationService notificationService;

    private ReportService reportService;

    @BeforeEach
    void setUp() {
        lenient().when(userMapper.selectByIds(any())).thenReturn(List.of(user(20L, "举报同学"), user(10L, "卖家")));
        lenient().when(storageService.generatePresignedGet(eq(StorageBucketType.PRIVATE_EVIDENCE), anyString(), eq(Duration.ofMinutes(5))))
                .thenAnswer(inv -> "https://private.r2.local/" + inv.getArgument(1) + "?sig=5m");
        reportService = new ReportService(
                reportMapper,
                itemMapper,
                orderMapper,
                userMapper,
                mediaUploadService,
                storageService,
                turnstileVerifier,
                new DfaSensitiveWordFilter(Set.of("代考")),
                adminModerationService,
                notificationService,
                new ObjectMapper()
        );
    }

    @Test
    void submitReportVerifiesTurnstileBindsPrivateEvidenceAndGeneratesShortLivedGetUrls() {
        ItemEntity item = new ItemEntity();
        item.setId(100L);
        item.setSellerId(10L);
        item.setTitle("二手耳机");
        item.setStatus(ItemStatus.ON_SALE);
        when(itemMapper.selectById(100L)).thenReturn(item);
        when(itemMapper.selectByIds(any())).thenReturn(List.of(item));

        doAnswer(inv -> {
            ReportEntity r = inv.getArgument(0);
            r.setId(77L);
            return 1;
        }).when(reportMapper).insert(any(ReportEntity.class));

        ReportData created = reportService.submitReport(
                20L,
                new ReportService.SubmitReportCommand(
                        ReportTargetType.ITEM,
                        100L,
                        "虚假描述",
                        "实拍图片与网图盗用不符",
                        List.of("reports/20/202612/ev1.png"),
                        "turnstile-tok"
                ),
                "198.51.100.2"
        );

        assertThat(created.id()).isEqualTo(77L);
        assertThat(created.targetOwnerId()).isEqualTo(10L);
        assertThat(created.evidenceUrls()).containsExactly("https://private.r2.local/reports/20/202612/ev1.png?sig=5m");

        verify(turnstileVerifier).verify("turnstile-tok", "report", "198.51.100.2");
        verify(mediaUploadService).validateAndBindKeys(20L, StorageBucketType.PRIVATE_EVIDENCE, List.of("reports/20/202612/ev1.png"));
    }

    @Test
    void getReportDetailEnforcesReporterOrAdminOnly() {
        ReportEntity report = new ReportEntity();
        report.setId(88L);
        report.setReporterId(20L);
        report.setTargetType(ReportTargetType.ITEM.name());
        report.setTargetId(100L);
        report.setReason("违禁品");
        report.setStatus(ReportStatus.PENDING.name());
        report.setEvidenceKeys("[\"reports/20/202612/ev1.png\"]");
        when(reportMapper.selectById(88L)).thenReturn(report);

        assertThatThrownBy(() -> reportService.getReportDetail(999L, false, 88L))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.FORBIDDEN);

        ReportData forAdmin = reportService.getReportDetail(1L, true, 88L);
        assertThat(forAdmin.evidenceUrls()).hasSize(1);
    }

    @Test
    void handleReportDispatchesBanCascadeAndNotifiesReporter() {
        ReportEntity report = new ReportEntity();
        report.setId(89L);
        report.setReporterId(20L);
        report.setTargetType(ReportTargetType.ORDER.name());
        report.setTargetId(500L);
        report.setReason("面交放鸽子并辱骂");
        report.setStatus(ReportStatus.PENDING.name());
        when(reportMapper.selectById(89L)).thenReturn(report);
        when(reportMapper.markHandledConditionally(eq(89L), eq(ReportStatus.RESOLVED.name()), eq(1L), anyString(), any()))
                .thenReturn(1);

        OrderEntity order = new OrderEntity();
        order.setId(500L);
        order.setOrderNo("ORD500");
        order.setItemId(100L);
        order.setBuyerId(20L);
        order.setSellerId(10L);
        order.setStatus(OrderStatus.MEETUP_PENDING.name());
        when(orderMapper.selectById(500L)).thenReturn(order);
        when(orderMapper.selectByIds(any())).thenReturn(List.of(order));
        when(adminModerationService.banUser(eq(1L), eq(10L), anyString()))
                .thenReturn(new BanCascadeResult(10L, 1, 1));

        reportService.handleReport(1L, 89L, new ReportService.HandleReportCommand(
                ReportResolutionAction.BAN_TARGET_USER,
                null,
                "核实属实，封禁卖家账号"
        ));

        verify(adminModerationService).banUser(eq(1L), eq(10L), anyString());
        verify(notificationService).notifyUserAfterCommitSafely(
                eq(20L), eq(NotificationType.SYSTEM), anyString(), anyString(), eq("REPORT"), eq(89L)
        );
    }

    private UserEntity user(Long id, String nickname) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setNickname(nickname);
        return u;
    }
}
