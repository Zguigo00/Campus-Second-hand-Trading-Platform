package com.campus.trading.domain.auth;

import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapRunnerTest {

    @Mock
    private UserMapper userMapper;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Test
    void createsAdminIdempotentlyWhenEnvironmentConfigured() {
        AuthProperties props = new AuthProperties();
        props.getBootstrapAdmin().setStudentNo("ADMIN001");
        props.getBootstrapAdmin().setEmail("admin@campus.edu.cn");
        props.getBootstrapAdmin().setPassword("StrongAdminPass123!");
        props.getBootstrapAdmin().setNickname("学院管理员");

        when(userMapper.selectCount(any())).thenReturn(0L);

        AdminBootstrapRunner runner = new AdminBootstrapRunner(props, userMapper, passwordEncoder);
        runner.run(null);

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(passwordEncoder.matches("StrongAdminPass123!", captor.getValue().getPasswordHash())).isTrue();
    }

    @Test
    void skipsWhenAdminAlreadyExists() {
        AuthProperties props = new AuthProperties();
        props.getBootstrapAdmin().setStudentNo("ADMIN001");
        props.getBootstrapAdmin().setEmail("admin@campus.edu.cn");
        props.getBootstrapAdmin().setPassword("StrongAdminPass123!");

        when(userMapper.selectCount(any())).thenReturn(1L);

        AdminBootstrapRunner runner = new AdminBootstrapRunner(props, userMapper, passwordEncoder);
        runner.run(null);

        verify(userMapper, never()).insert(any(UserEntity.class));
    }

    @Test
    void skipsSafelyWhenBootstrapCredentialsBlank() {
        AuthProperties props = new AuthProperties();
        AdminBootstrapRunner runner = new AdminBootstrapRunner(props, userMapper, passwordEncoder);
        runner.run(null);

        verify(userMapper, never()).selectCount(any());
        verify(userMapper, never()).insert(any(UserEntity.class));
    }
}
