package com.campus.trading.domain.event;

import com.campus.trading.domain.order.OrderEntity;
import com.campus.trading.domain.order.OrderMapper;
import com.campus.trading.domain.order.OrderService;
import com.campus.trading.domain.order.OrderStatus;
import com.campus.trading.domain.order.OrderTimeoutConsumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxAndDelayQueueTest {

    @Mock
    private OutboxEventMapper outboxEventMapper;
    @Mock
    private DomainEventPublisher domainEventPublisher;
    @Mock
    private StringRedisTemplate stateRedisTemplate;
    @Mock
    private ZSetOperations<String, String> zSetOperations;
    @Mock
    private OrderService orderService;
    @Mock
    private OrderMapper orderMapper;

    @BeforeEach
    void setUp() {
        lenient().when(stateRedisTemplate.opsForZSet()).thenReturn(zSetOperations);
    }

    @Test
    void outboxRelayMarksSentOnSuccessAndRetriesOnFailure() {
        OutboxEventEntity okEvent = event(1L, OutboxEventType.ORDER_CONFIRM_TIMEOUT.name(), "101");
        OutboxEventEntity failEvent = event(2L, OutboxEventType.ORDER_MEETUP_TIMEOUT.name(), "102");
        when(outboxEventMapper.findPendingBatch(any(LocalDateTime.class), eq(50))).thenReturn(List.of(okEvent, failEvent));
        doNothing()
                .when(domainEventPublisher)
                .publishDelayed(eq(OutboxEventType.ORDER_CONFIRM_TIMEOUT.name()), eq("101"), anyString(), any(Instant.class));
        doThrow(new RuntimeException("redis timeout"))
                .when(domainEventPublisher)
                .publishDelayed(eq(OutboxEventType.ORDER_MEETUP_TIMEOUT.name()), eq("102"), anyString(), any(Instant.class));

        OutboxRelayScheduler relay = new OutboxRelayScheduler(outboxEventMapper, domainEventPublisher);
        relay.relayPendingEvents();

        verify(outboxEventMapper).markSent(1L);
        verify(outboxEventMapper, never()).markSent(2L);
        verify(outboxEventMapper).markRetryOrFailed(eq(2L), eq(10), eq("redis timeout"));
    }

    @Test
    void redisDelayPublisherAddsMemberWithEpochMillisScore() {
        OutboxRedisDelayPublisher publisher = new OutboxRedisDelayPublisher(stateRedisTemplate);
        Instant executeAt = Instant.ofEpochMilli(1_800_000_000_000L);

        publisher.publishDelayed(OutboxEventType.ORDER_CONFIRM_TIMEOUT.name(), "555", "{}", executeAt);

        verify(zSetOperations).add(
                OutboxRedisDelayPublisher.DELAY_QUEUE_KEY,
                "ORDER_CONFIRM_TIMEOUT:555",
                1_800_000_000_000.0
        );
    }

    @Test
    void rabbitMqDelayPublisherSendsDelayedMessageToConfiguredExchange() {
        RabbitTemplate rabbitTemplate = org.mockito.Mockito.mock(RabbitTemplate.class);
        RabbitMqDelayPublisher publisher = new RabbitMqDelayPublisher(rabbitTemplate, "campus.order.delay.exchange", "order.timeout.delay");

        publisher.publishDelayed(OutboxEventType.ORDER_CONFIRM_TIMEOUT.name(), "888", "{\"orderId\":888}", Instant.now().plusSeconds(60));

        verify(rabbitTemplate).convertAndSend(
                eq("campus.order.delay.exchange"),
                eq("order.timeout.delay"),
                eq("{\"orderId\":888}"),
                any(MessagePostProcessor.class)
        );
    }

    @Test
    void timeoutConsumerProcessesDueMembersRequeuesWithDlqBoundAndAdvancesFallbackCursor() {
        OutboxRedisDelayPublisher delayPublisher = org.mockito.Mockito.mock(OutboxRedisDelayPublisher.class);
        when(delayPublisher.popDueMembers(anyLong(), eq(50)))
                .thenReturn(List.of("ORDER_CONFIRM_TIMEOUT:701", "ORDER_MEETUP_TIMEOUT:702"));
        when(orderService.cancelExpiredOrder(701L, OrderStatus.PENDING_CONFIRM)).thenReturn(true);
        when(orderService.cancelExpiredOrder(702L, OrderStatus.MEETUP_PENDING))
                .thenThrow(new RuntimeException("db connection reset"));
        when(delayPublisher.requeueOrMoveToDlq(eq("ORDER_MEETUP_TIMEOUT:702"), anyLong(), eq(5))).thenReturn(true);

        OrderTimeoutConsumer consumer = new OrderTimeoutConsumer(Optional.of(delayPublisher), orderService, orderMapper);
        consumer.pollDelayQueue();

        verify(orderService).cancelExpiredOrder(701L, OrderStatus.PENDING_CONFIRM);
        verify(delayPublisher).clearRetryCount("ORDER_CONFIRM_TIMEOUT:701");
        verify(delayPublisher).requeueOrMoveToDlq(eq("ORDER_MEETUP_TIMEOUT:702"), anyLong(), eq(5));

        OrderEntity dbExpired = new OrderEntity();
        dbExpired.setId(703L);
        dbExpired.setStatus(OrderStatus.PENDING_CONFIRM.name());
        when(orderMapper.findExpiredOrders(eq(0L), any(LocalDateTime.class), eq(50))).thenReturn(List.of(dbExpired));
        when(orderService.cancelExpiredOrder(703L, OrderStatus.PENDING_CONFIRM)).thenReturn(true);

        consumer.scanExpiredOrdersFallback();

        verify(orderService).cancelExpiredOrder(703L, OrderStatus.PENDING_CONFIRM);
        verify(zSetOperations, never()).add(anyString(), anyString(), anyDouble());
    }

    private OutboxEventEntity event(Long id, String type, String aggregateId) {
        OutboxEventEntity e = new OutboxEventEntity();
        e.setId(id);
        e.setEventType(type);
        e.setAggregateId(aggregateId);
        e.setPayload("{\"orderId\":" + aggregateId + "}");
        e.setStatus(OutboxEventStatus.PENDING.name());
        e.setExecuteAt(LocalDateTime.now(OrderService.APP_ZONE).plusMinutes(5));
        e.setRetryCount(0);
        return e;
    }
}
