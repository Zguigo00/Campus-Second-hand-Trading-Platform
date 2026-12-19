package com.campus.trading.domain.review;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import com.campus.trading.common.sensitive.DfaSensitiveWordFilter;
import com.campus.trading.domain.notification.NotificationService;
import com.campus.trading.domain.notification.NotificationType;
import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewServiceTest {

    @Mock
    private OrderReviewMapper orderReviewMapper;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private UserMapper userMapper;

    @Mock
    private NotificationService notificationService;

    private ReviewService reviewService;

    @BeforeEach
    void setUp() {
        DfaSensitiveWordFilter filter = new DfaSensitiveWordFilter(Set.of("代考", "刷单"));
        reviewService = new ReviewService(orderReviewMapper, orderMapper, userMapper, filter, notificationService);
    }

    @Test
    void creditDeltaMappingFollowsSpecificationForRatingsOneToFive() {
        assertThat(ReviewService.creditDeltaForRating(5)).isEqualTo(2);
        assertThat(ReviewService.creditDeltaForRating(4)).isEqualTo(1);
        assertThat(ReviewService.creditDeltaForRating(3)).isEqualTo(0);
        assertThat(ReviewService.creditDeltaForRating(2)).isEqualTo(-3);
        assertThat(ReviewService.creditDeltaForRating(1)).isEqualTo(-3);

        assertThat(ReviewService.positiveIncrementForRating(5)).isEqualTo(1);
        assertThat(ReviewService.positiveIncrementForRating(4)).isEqualTo(1);
        assertThat(ReviewService.positiveIncrementForRating(3)).isEqualTo(0);
        assertThat(ReviewService.positiveIncrementForRating(2)).isEqualTo(0);
        assertThat(ReviewService.positiveIncrementForRating(1)).isEqualTo(0);

        assertThatThrownBy(() -> ReviewService.creditDeltaForRating(0))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.BAD_REQUEST);
        assertThatThrownBy(() -> ReviewService.creditDeltaForRating(6))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    @Test
    void buyerReviewOnCompletedOrderUpdatesSellerCreditAndSendsNotification() {
        OrderEntity order = completedOrder(500L, 20L, 10L);
        when(orderMapper.selectById(500L)).thenReturn(order);
        when(orderReviewMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            OrderReviewEntity e = inv.getArgument(0);
            e.setId(900L);
            return 1;
        }).when(orderReviewMapper).insert(any(OrderReviewEntity.class));
        when(userMapper.applyReviewMetrics(10L, 2, 1)).thenReturn(1);
        when(userMapper.selectByIds(any())).thenReturn(List.of(user(20L, "买家小明"), user(10L, "卖家学长")));

        OrderReviewData result = reviewService.createReview(20L, 500L, 5, " 准时面交，成色很新 ");

        assertThat(result.id()).isEqualTo(900L);
        assertThat(result.reviewerId()).isEqualTo(20L);
        assertThat(result.revieweeId()).isEqualTo(10L);
        assertThat(result.rating()).isEqualTo(5);
        assertThat(result.comment()).isEqualTo("准时面交，成色很新");

        verify(userMapper).applyReviewMetrics(10L, 2, 1);
        verify(notificationService).notifyUser(
                eq(10L),
                eq(NotificationType.ORDER_REVIEWED),
                any(),
                contains("5 星"),
                eq("ORDER"),
                eq(500L)
        );
    }

    @Test
    void rejectsNonCompletedOrderNonParticipantSensitiveWordsAndDuplicates() {
        OrderEntity pendingOrder = completedOrder(501L, 20L, 10L);
        pendingOrder.setStatus(OrderStatus.MEETUP_PENDING.name());
        when(orderMapper.selectById(501L)).thenReturn(pendingOrder);

        assertThatThrownBy(() -> reviewService.createReview(20L, 501L, 5, "好评"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        OrderEntity completed = completedOrder(502L, 20L, 10L);
        when(orderMapper.selectById(502L)).thenReturn(completed);

        assertThatThrownBy(() -> reviewService.createReview(999L, 502L, 5, "路人评价"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        assertThatThrownBy(() -> reviewService.createReview(20L, 502L, 5, "接代考广告"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.BAD_REQUEST);

        when(orderReviewMapper.selectCount(any())).thenReturn(0L);
        when(orderReviewMapper.insert(any(OrderReviewEntity.class)))
                .thenThrow(new DuplicateKeyException("uk_review_order_reviewer"));

        assertThatThrownBy(() -> reviewService.createReview(10L, 502L, 2, "并发重复提交"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        verify(userMapper, never()).applyReviewMetrics(any(), anyInt(), anyInt());
    }

    @Test
    void listOrderReviewsAllowsParticipantsAndAdminButForbidsOutsider() {
        OrderEntity completed = completedOrder(503L, 20L, 10L);
        when(orderMapper.selectById(503L)).thenReturn(completed);
        when(orderReviewMapper.selectList(any())).thenReturn(List.of());

        assertThat(reviewService.listOrderReviews(20L, false, 503L)).isEmpty();
        assertThat(reviewService.listOrderReviews(999L, true, 503L)).isEmpty();
        assertThatThrownBy(() -> reviewService.listOrderReviews(999L, false, 503L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void userReputationComputesPositiveRateAndReturnsPagedReviews() {
        UserEntity seller = user(10L, "卖家学长");
        seller.setCreditScore(108);
        seller.setPositiveReviews(9);
        seller.setTotalReviews(10);
        when(userMapper.selectById(10L)).thenReturn(seller);

        OrderReviewEntity entity = new OrderReviewEntity();
        entity.setId(901L);
        entity.setOrderId(500L);
        entity.setReviewerId(20L);
        entity.setRevieweeId(10L);
        entity.setRating(4);
        entity.setComment("挺好的");
        entity.setCreatedAt(LocalDateTime.of(2026, 12, 19, 17, 0));

        Page<OrderReviewEntity> page = new Page<>(1, 10, 1);
        page.setRecords(List.of(entity));
        when(orderReviewMapper.selectPage(any(), any())).thenReturn(page);
        when(userMapper.selectByIds(any())).thenReturn(List.of(user(20L, "买家小明")));

        UserReputationData rep = reviewService.getUserReputation(10L, 1, 10);

        assertThat(rep.creditScore()).isEqualTo(108);
        assertThat(rep.positiveReviews()).isEqualTo(9);
        assertThat(rep.totalReviews()).isEqualTo(10);
        assertThat(rep.positiveRate()).isEqualTo(90.0);
        assertThat(rep.reviews().records()).hasSize(1);
        assertThat(rep.reviews().records().get(0).reviewerNickname()).isEqualTo("买家小明");
    }

    private OrderEntity completedOrder(Long id, Long buyerId, Long sellerId) {
        OrderEntity order = new OrderEntity();
        order.setId(id);
        order.setOrderNo("ORD202612190001");
        order.setBuyerId(buyerId);
        order.setSellerId(sellerId);
        order.setStatus(OrderStatus.COMPLETED.name());
        return order;
    }

    private UserEntity user(Long id, String nickname) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setNickname(nickname);
        u.setCreditScore(100);
        u.setPositiveReviews(0);
        u.setTotalReviews(0);
        return u;
    }
}
