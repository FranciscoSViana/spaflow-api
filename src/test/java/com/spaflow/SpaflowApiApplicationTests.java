package com.spaflow;

import com.spaflow.booking.adapter.in.scheduler.BookingExpirationScheduler;
import com.spaflow.customer.adapter.in.scheduler.OtpNotificationScheduler;
import com.spaflow.shared.adapter.in.scheduler.RateLimitCleanupScheduler;
import com.spaflow.shared.support.PostgresTestConfiguration;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(PostgresTestConfiguration.class)
class SpaflowApiApplicationTests {

    @DynamicPropertySource
    static void securityProperties(
            DynamicPropertyRegistry registry
    ) {

        TestJwtKeys.register(registry);
    }

    @Autowired
    private ApplicationContext context;

    @Autowired
    private Environment environment;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void contextLoads() {

        assertThat(context).isNotNull();
    }

    @Test
    void shouldActivateTestProfile() {

        assertThat(environment.getActiveProfiles())
                .contains("test");
    }

    @Test
    void shouldDisableBookingExpirationScheduler() {

        assertThat(
                context.getBeansOfType(
                        BookingExpirationScheduler.class
                )
        ).isEmpty();
    }

    @Test
    void shouldDisableOtpNotificationScheduler() {

        assertThat(
                context.getBeansOfType(
                        OtpNotificationScheduler.class
                )
        ).isEmpty();
    }

    @Test
    void shouldDisableRateLimitCleanupScheduler() {

        assertThat(
                context.getBeansOfType(
                        RateLimitCleanupScheduler.class
                )
        ).isEmpty();
    }

    @Test
    void shouldConnectToManagedPostgresContainer() {

        Integer result = jdbc.queryForObject(
                "SELECT 1",
                Integer.class
        );

        assertThat(result).isEqualTo(1);
    }
}
