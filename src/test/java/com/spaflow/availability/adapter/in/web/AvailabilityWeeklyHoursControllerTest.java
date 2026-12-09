package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AvailabilityWeeklyHoursControllerTest {

    @Mock
    private AvailabilityApplicationService service;

    private AvailabilityController controller;

    private UUID tenantId;
    private UUID professionalId;
    private UUID hoursId;

    private Jwt jwt;

    private WeeklyHours original;

    @BeforeEach
    void setUp() {

        controller = new AvailabilityController(service);

        tenantId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        hoursId = UUID.randomUUID();

        jwt = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(UUID.randomUUID().toString())
                .claim("tenant_id", tenantId.toString())
                .build();

        original = new WeeklyHours(
                hoursId,
                tenantId,
                professionalId,
                DayOfWeek.MONDAY,
                LocalTime.of(8, 0),
                LocalTime.of(12, 0)
        );
    }

    @Test
    void shouldListAllWeeklyHoursForProfessional() {

        when(service.hours(
                tenantId,
                professionalId
        )).thenReturn(List.of(original));

        var result = controller.hours(
                jwt,
                professionalId,
                null
        );

        assertThat(result)
                .containsExactly(original);

        verify(service).hours(
                tenantId,
                professionalId
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void shouldListAllSpaWeeklyHours() {

        when(service.hours(
                tenantId,
                null
        )).thenReturn(List.of());

        var result = controller.hours(
                jwt,
                null,
                null
        );

        assertThat(result).isEmpty();

        verify(service).hours(
                tenantId,
                null
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void shouldPreserveDayOfWeekFilter() {

        when(service.hours(
                tenantId,
                professionalId,
                DayOfWeek.MONDAY
        )).thenReturn(List.of(original));

        var result = controller.hours(
                jwt,
                professionalId,
                DayOfWeek.MONDAY
        );

        assertThat(result)
                .containsExactly(original);

        verify(service).hours(
                tenantId,
                professionalId,
                DayOfWeek.MONDAY
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void shouldFindHoursUsingAuthenticatedTenant() {

        when(service.findHours(
                tenantId,
                hoursId
        )).thenReturn(original);

        var response = controller.findHours(
                jwt,
                hoursId
        );

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(response.getBody())
                .isEqualTo(original);

        verify(service).findHours(
                tenantId,
                hoursId
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void shouldUpdateHoursUsingAuthenticatedTenant() {

        var request =
                new AvailabilityController.UpdateHoursRequest(
                        DayOfWeek.TUESDAY,
                        LocalTime.of(10, 0),
                        LocalTime.of(16, 0)
                );

        WeeklyHours updated = new WeeklyHours(
                hoursId,
                tenantId,
                professionalId,
                request.dayOfWeek(),
                request.start(),
                request.end()
        );

        when(service.updateHours(
                tenantId,
                hoursId,
                request.dayOfWeek(),
                request.start(),
                request.end()
        )).thenReturn(updated);

        var response = controller.updateHours(
                jwt,
                hoursId,
                request
        );

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.OK);

        assertThat(response.getBody())
                .isEqualTo(updated);

        verify(service).updateHours(
                tenantId,
                hoursId,
                request.dayOfWeek(),
                request.start(),
                request.end()
        );

        verifyNoMoreInteractions(service);
    }

    @Test
    void shouldDeleteHoursUsingAuthenticatedTenant() {

        var response = controller.deleteHours(
                jwt,
                hoursId
        );

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(response.getBody())
                .isNull();

        verify(service).deleteHours(
                tenantId,
                hoursId
        );

        verifyNoMoreInteractions(service);
    }
}
