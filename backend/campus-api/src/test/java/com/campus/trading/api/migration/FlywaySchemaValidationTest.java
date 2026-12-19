package com.campus.trading.api.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.MySQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class FlywaySchemaValidationTest {

    private static final List<String> REQUIRED_TABLES = List.of(
            "colleges",
            "categories",
            "pickup_points",
            "announcements",
            "users",
            "items",
            "item_images",
            "media_uploads",
            "orders",
            "outbox_events",
            "item_comments",
            "chat_sessions",
            "chat_messages",
            "sys_notifications",
            "order_reviews",
            "reports",
            "audit_logs"
    );

    @Test
    void schemaMigrationContainsAllCoreTablesIndexesAndConstraints() throws Exception {
        ClassPathResource v1 = new ClassPathResource("db/migration/V1__init_schema.sql");
        assertThat(v1.exists()).as("V1__init_schema.sql must exist").isTrue();

        String sql = v1.getContentAsString(StandardCharsets.UTF_8);
        String lowerSql = sql.toLowerCase(Locale.ROOT);

        for (String table : REQUIRED_TABLES) {
            assertThat(lowerSql)
                    .as("Missing table definition: " + table)
                    .contains("create table " + table);
        }

        assertThat(lowerSql).contains("locked_stock");
        assertThat(lowerSql).contains("token_valid_after");
        assertThat(lowerSql).contains("with parser ngram");
        assertThat(lowerSql).contains("uk_users_student_no");
        assertThat(lowerSql).contains("uk_users_email");
        assertThat(lowerSql).contains("uk_chat_item_buyer_seller");
        assertThat(lowerSql).contains("uk_review_order_reviewer");
    }

    @Test
    void referenceSeedMigrationNeverHardcodesUserAccountsOrPasswords() throws Exception {
        ClassPathResource v2 = new ClassPathResource("db/migration/V2__seed_reference_data.sql");
        assertThat(v2.exists()).as("V2__seed_reference_data.sql must exist").isTrue();

        String sql = v2.getContentAsString(StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        assertThat(sql).contains("insert into colleges");
        assertThat(sql).contains("insert into categories");
        assertThat(sql).contains("insert into pickup_points");
        assertThat(sql).doesNotContain("insert into users");
        assertThat(sql).doesNotContain("password_hash");

        ClassPathResource v3 = new ClassPathResource("db/migration/V3__nullable_item_order_optional_fields.sql");
        assertThat(v3.exists()).as("V3__nullable_item_order_optional_fields.sql must exist").isTrue();
        String v3Sql = v3.getContentAsString(StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        assertThat(v3Sql).contains("alter table items").contains("college_id bigint null").contains("pickup_point_id bigint null");
        assertThat(v3Sql).contains("alter table orders");

        ClassPathResource v4 = new ClassPathResource("db/migration/V4__custom_pickup_location.sql");
        assertThat(v4.exists()).as("V4__custom_pickup_location.sql must exist").isTrue();
        String v4Sql = v4.getContentAsString(StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        assertThat(v4Sql).contains("alter table items").contains("pickup_location varchar(100) null");
        assertThat(v4Sql).contains("alter table orders").contains("update items").contains("update orders");
    }

    @Test
    @EnabledIf("isDockerAvailable")
    void flywayMigrationsExecuteCleanlyAgainstRealMysql8() {
        try (MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0")
                .withDatabaseName("campus_trading_test")
                .withUsername("test")
                .withPassword("test")) {
            mysql.start();

            Flyway flyway = Flyway.configure()
                    .dataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword())
                    .locations("classpath:db/migration")
                    .load();

            var result = flyway.migrate();
            assertThat(result.migrationsExecuted).isEqualTo(4);
        }
    }

    static boolean isDockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
