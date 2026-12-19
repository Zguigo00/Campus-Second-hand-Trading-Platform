package com.campus.trading.common.idempotent;

import com.campus.trading.common.api.ErrorCode;
import com.campus.trading.common.exception.BusinessException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotentAspectTest {

    @Mock
    private StringRedisTemplate stateRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOps;

    private IdempotencyTokenService tokenService;
    private IdempotentAspect aspect;

    @BeforeEach
    void setUp() {
        lenient().when(stateRedisTemplate.opsForValue()).thenReturn(valueOps);
        tokenService = new IdempotencyTokenService(stateRedisTemplate);
        aspect = new IdempotentAspect(tokenService, () -> Optional.of(55L));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @SuppressWarnings("unchecked")
    void allowsFirstSubmissionAndRejectsReplay() throws Throwable {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/orders");
        req.addHeader("Idempotency-Key", "idem-token-1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        when(pjp.proceed()).thenReturn("created");
        Idempotent annotation = DummyOrderApi.class.getDeclaredMethod("create").getAnnotation(Idempotent.class);

        when(stateRedisTemplate.execute(any(RedisScript.class), anyList(), any()))
                .thenReturn(1L)
                .thenReturn(0L);

        assertThat(aspect.around(pjp, annotation)).isEqualTo("created");
        assertThatThrownBy(() -> aspect.around(pjp, annotation))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IDEMPOTENT_REPLAY);
    }

    @Test
    void rejectsMissingIdempotencyHeader() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/orders");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));
        ProceedingJoinPoint pjp = mock(ProceedingJoinPoint.class);
        Idempotent annotation = DummyOrderApi.class.getDeclaredMethod("create").getAnnotation(Idempotent.class);

        assertThatThrownBy(() -> aspect.around(pjp, annotation))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.BAD_REQUEST);
    }

    static class DummyOrderApi {
        @Idempotent
        public String create() {
            return "created";
        }
    }
}
