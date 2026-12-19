package com.campus.trading.domain.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.trading.domain.user.UserEntity;
import com.campus.trading.domain.user.UserMapper;
import com.campus.trading.domain.user.UserRole;
import com.campus.trading.domain.user.UserStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Component
@EnableConfigurationProperties(AuthProperties.class)
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final AuthProperties authProperties;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(AuthProperties authProperties, UserMapper userMapper, PasswordEncoder passwordEncoder) {
        this.authProperties = authProperties;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        AuthProperties.BootstrapAdmin cfg = authProperties.getBootstrapAdmin();
        if (isBlank(cfg.getStudentNo()) || isBlank(cfg.getEmail()) || isBlank(cfg.getPassword())) {
            return;
        }

        String normalizedEmail = cfg.getEmail().trim().toLowerCase(Locale.ROOT);
        String normalizedStudentNo = cfg.getStudentNo().trim();

        Long existing = userMapper.selectCount(new LambdaQueryWrapper<UserEntity>()
                .eq(UserEntity::getStudentNo, normalizedStudentNo)
                .or()
                .eq(UserEntity::getEmail, normalizedEmail));
        if (existing != null && existing > 0) {
            log.info("Bootstrap admin already exists, skipping creation");
            return;
        }

        UserEntity admin = new UserEntity();
        admin.setStudentNo(normalizedStudentNo);
        admin.setEmail(normalizedEmail);
        admin.setPasswordHash(passwordEncoder.encode(cfg.getPassword()));
        admin.setNickname(isBlank(cfg.getNickname()) ? "学院管理员" : cfg.getNickname().trim());
        admin.setRole(UserRole.ADMIN);
        admin.setStatus(UserStatus.ACTIVE);
        admin.setCreditScore(100);
        admin.setPositiveReviews(0);
        admin.setTotalReviews(0);
        admin.setTokenValidAfter(LocalDateTime.ofInstant(
                Instant.now().truncatedTo(ChronoUnit.MILLIS).minusSeconds(1),
                AuthService.APP_ZONE
        ));

        try {
            userMapper.insert(admin);
            log.info("Bootstrapped initial ADMIN account from environment configuration");
        } catch (DuplicateKeyException ex) {
            log.info("Bootstrap admin already created concurrently, skipping");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
