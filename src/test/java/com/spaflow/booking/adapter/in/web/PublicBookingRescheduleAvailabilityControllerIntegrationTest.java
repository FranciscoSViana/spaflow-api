package com.spaflow.booking.adapter.in.web;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.shared.config.RateLimitProperties;
import com.spaflow.shared.support.MutableClock;
import com.spaflow.shared.support.MutableClockTestConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(MutableClockTestConfiguration.class)
class PublicBookingRescheduleAvailabilityControllerIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final String CLIENT_IP = "192.0.2.130";

    private static final String READ_IP_POLICY = "BOOKING_ACCESS_READ_IP";

    private static final String READ_BOOKING_POLICY = "BOOKING_ACCESS_READ_BOOKING";

    private static final String RESCHEDULE_IP_POLICY = "BOOKING_ACCESS_RESCHEDULE_IP";

    private static final String RESCHEDULE_BOOKING_POLICY = "BOOKING_ACCESS_RESCHEDULE_BOOKING";

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private BookingPolicyRepositoryPort bookingPolicies;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private RateLimitService rateLimit;

    @Autowired
    private AvailabilityApplicationService availabilityService;

    @Autowired
    private MutableClock mutableClock;

    private Fixture fixture;

    private PublicBookingFixture booking;

    private Instant originalStart;

    private LocalDate bookingDate;

    private String token;

    @BeforeEach
    void prepareBooking() throws Exception {

        mutableClock.reset();

        fixture = createFixture();

        booking = createPublicBooking(fixture);

        originalStart = fixture.start();

        bookingDate = originalStart
                .atZone(ZONE)
                .toLocalDate();

        setStatus("CONFIRMED");

        token = issueValidToken(booking);
    }

    @AfterEach
    void resetClock() {

        mutableClock.reset();
    }

    @Test
    void shouldReturnAuthorizedAvailability()
            throws Exception {

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(booking.bookingId().toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(0))
                .andExpect(jsonPath("$.timezone")
                        .value(ZONE.getId()))
                .andExpect(jsonPath("$.durationMinutes")
                        .value(60))
                .andExpect(jsonPath("$.from")
                        .value(bookingDate.toString()))
                .andExpect(jsonPath("$.to")
                        .value(bookingDate.toString()))
                .andExpect(jsonPath("$.days.length()")
                        .value(1))
                .andExpect(jsonPath("$.days[0].date")
                        .value(bookingDate.toString()))
                .andExpect(jsonPath("$.days[0].slots")
                        .isNotEmpty());

        assertBookingUnchanged();
    }

    @Test
    void shouldExcludeOriginalStartButAllowOverlappingOwnBooking()
            throws Exception {

        Instant overlappingStart =
                originalStart.plusSeconds(15 * 60);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                originalStart.toString()
                        ))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                overlappingStart.toString()
                        )));

        assertBookingUnchanged();
    }

    @Test
    void shouldReturnSevenInclusiveDays()
            throws Exception {

        availability(
                token,
                bookingDate,
                bookingDate.plusDays(6)
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()")
                        .value(7));

        assertBookingUnchanged();
    }

    @Test
    void shouldRejectRangeLongerThanSevenDays()
            throws Exception {

        availability(
                token,
                bookingDate,
                bookingDate.plusDays(7)
        )
                .andExpect(status().isBadRequest());

        assertBookingUnchanged();
    }

    @Test
    void shouldRejectInvertedRange()
            throws Exception {

        availability(
                token,
                bookingDate,
                bookingDate.minusDays(1)
        )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPastDate()
            throws Exception {

        LocalDate yesterday =
                mutableClock.instant()
                        .atZone(ZONE)
                        .toLocalDate().minusDays(1);

        availability(
                token,
                yesterday,
                yesterday
        )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectDateBeyondTechnicalHorizon()
            throws Exception {

        LocalDate date =
                mutableClock.instant()
                        .atZone(ZONE)
                        .toLocalDate().plusDays(91);

        availability(
                token,
                date,
                date
        )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectMissingFromParameter()
            throws Exception {

        mvc.perform(
                        get(path(booking))
                                .param(
                                        "to",
                                        bookingDate.toString()
                                )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectMissingToParameter()
            throws Exception {

        mvc.perform(
                        get(path(booking))
                                .param(
                                        "from",
                                        bookingDate.toString()
                                )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidDateFormat()
            throws Exception {

        mvc.perform(
                        get(path(booking))
                                .param("from", "invalid-date")
                                .param(
                                        "to",
                                        bookingDate.toString()
                                )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectMissingCredential()
            throws Exception {

        availability(
                null,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));
    }

    @Test
    void shouldRejectUnknownCredential()
            throws Exception {

        availability(
                crypto.generateToken(),
                bookingDate,
                bookingDate
        )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExpiredCredential()
            throws Exception {

        Instant now = mutableClock.instant();

        String expiredToken = issueToken(
                booking,
                now.minusSeconds(120),
                now.minusSeconds(60),
                null
        );

        availability(
                expiredToken,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectRevokedCredential()
            throws Exception {

        Instant now = mutableClock.instant();

        String revokedToken = issueToken(
                booking,
                now.minusSeconds(120),
                now.plusSeconds(1800),
                now.minusSeconds(60)
        );

        availability(
                revokedToken,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectCredentialFromAnotherTenant()
            throws Exception {

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        mvc.perform(
                        get(path(anotherBooking))
                                .param(
                                        "from",
                                        bookingDate.toString()
                                )
                                .param(
                                        "to",
                                        bookingDate.toString()
                                )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectCredentialForAnotherBooking()
            throws Exception {

        mvc.perform(
                        get(
                                "/api/v1/public/"
                                        + booking.slug()
                                        + "/bookings/"
                                        + UUID.randomUUID()
                                        + "/availability"
                        )
                                .param(
                                        "from",
                                        bookingDate.toString()
                                )
                                .param(
                                        "to",
                                        bookingDate.toString()
                                )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectCancelledBooking()
            throws Exception {

        setStatus("CANCELLED");

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isConflict());
    }

    @Test
    void shouldAllowPendingBookingBeforeExpiration()
            throws Exception {

        setPendingExpiration(
                mutableClock.instant().plusSeconds(600)
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk());

        assertBookingUnchanged();
    }

    @Test
    void shouldRejectExpiredPendingBooking()
            throws Exception {

        setPendingExpiration(
                mutableClock.instant().minusSeconds(60)
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isConflict());

        assertThat(currentStatus())
                .isEqualTo("PENDING_CONFIRMATION");

        assertBookingUnchanged();
    }

    @Test
    void shouldRejectWhenRescheduleLimitIsZero()
            throws Exception {

        updatePolicy(
                new BookingPolicy(
                        120,
                        60,
                        12,
                        24,
                        3,
                        0
                )
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isConflict());

        assertBookingUnchanged();
    }

    @Test
    void shouldRejectWhenOriginalBookingViolatesRescheduleNotice()
            throws Exception {

        updatePolicy(
                new BookingPolicy(
                        120,
                        60,
                        12,
                        24 * 10,
                        3,
                        2
                )
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isConflict());
    }

    @Test
    void shouldReturnEmptySlotsBeyondBookingPolicy()
            throws Exception {

        updatePolicy(
                new BookingPolicy(
                        120,
                        1,
                        12,
                        24,
                        3,
                        2
                )
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].slots")
                        .isEmpty());

        assertBookingUnchanged();
    }

    @Test
    void shouldFilterSlotsBelowMinimumBookingNotice()
            throws Exception {

        updatePolicy(
                new BookingPolicy(
                        60 * 24 * 10,
                        60,
                        12,
                        24,
                        3,
                        2
                )
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].slots")
                        .isEmpty());

        assertBookingUnchanged();
    }

    @Test
    void shouldNotExposeSensitiveData()
            throws Exception {

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId")
                        .doesNotExist())
                .andExpect(jsonPath("$.tenantId")
                        .doesNotExist())
                .andExpect(jsonPath("$.email")
                        .doesNotExist())
                .andExpect(jsonPath("$.phone")
                        .doesNotExist())
                .andExpect(jsonPath("$.customerMessage")
                        .doesNotExist())
                .andExpect(jsonPath("$.tokenHash")
                        .doesNotExist())
                .andExpect(jsonPath("$.accessToken")
                        .doesNotExist());
    }

    @Test
    void shouldEnforceIpReadRateLimit()
            throws Exception {

        var policy = rateLimitProperties
                .policies()
                .get("BOOKING_ACCESS_READ_IP");

        for (int i = 0; i < policy.limit(); i++) {

            rateLimit.enforce(
                    "BOOKING_ACCESS_READ_IP",
                    CLIENT_IP
            );
        }

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(
                        HttpHeaders.RETRY_AFTER
                ));

        assertBookingUnchanged();
    }

    @Test
    void shouldEnforceBookingReadRateLimit()
            throws Exception {

        var policy = rateLimitProperties
                .policies()
                .get("BOOKING_ACCESS_READ_BOOKING");

        String subject = booking.tenantId()
                + ":"
                + booking.bookingId();

        for (int i = 0; i < policy.limit(); i++) {

            rateLimit.enforce(
                    "BOOKING_ACCESS_READ_BOOKING",
                    subject
            );
        }

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(
                        HttpHeaders.RETRY_AFTER
                ));

        assertBookingUnchanged();
    }

    @Test
    void shouldRescheduleUsingSlotReturnedByAvailability()
            throws Exception {

        MvcResult result = availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andReturn();

        var response = mapper.readTree(
                result.getResponse().getContentAsString()
        );

        Instant expectedStart = Instant.parse(
                response.get("currentStart").stringValue()
        );

        long expectedRevision = response
                .get("scheduleRevision")
                .asLong();

        var slots = response
                .get("days")
                .get(0)
                .get("slots");

        assertThat(slots.size()).isPositive();

        Instant requestedStart = Instant.parse(
                slots.get(0).get("start").stringValue()
        );

        Instant requestedEnd = Instant.parse(
                slots.get(0).get("end").stringValue()
        );

        assertThat(expectedStart)
                .isEqualTo(originalStart);

        assertThat(expectedRevision).isZero();

        assertThat(requestedStart)
                .isNotEqualTo(originalStart);

        reschedule(
                expectedStart,
                expectedRevision,
                requestedStart
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()))
                .andExpect(jsonPath("$.end")
                        .value(requestedEnd.toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.replayed")
                        .value(false));

        consultBooking(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1));
    }

    @Test
    void shouldReturnUpdatedRevisionAfterReschedule()
            throws Exception {

        Instant requestedStart =
                originalStart.plusSeconds(3600);

        reschedule(
                originalStart,
                0L,
                requestedStart
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1));

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.currentStart")
                        .value(requestedStart.toString()))
                .andExpect(jsonPath("$.currentEnd")
                        .value(
                                requestedStart
                                        .plusSeconds(3600)
                                        .toString()
                        ))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                requestedStart.toString()
                        ))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                originalStart.toString()
                        )));
    }

    @Test
    void shouldRejectAvailabilityAfterConsumingRescheduleLimit()
            throws Exception {

        updatePolicy(
                new BookingPolicy(
                        120,
                        60,
                        12,
                        24,
                        3,
                        1
                )
        );

        Instant requestedStart =
                originalStart.plusSeconds(3600);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk());

        reschedule(
                originalStart,
                0L,
                requestedStart
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false));

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isConflict());

        consultBooking(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false));
    }

    @Test
    void shouldShareReadQuotaBetweenManagementAndAvailability()
            throws Exception {

        long initialIpCount =
                rateLimitCount(READ_IP_POLICY);

        long initialBookingCount =
                rateLimitCount(READ_BOOKING_POLICY);

        consultBooking(token)
                .andExpect(status().isOk());

        assertThat(rateLimitCount(READ_IP_POLICY))
                .isEqualTo(initialIpCount + 1);

        assertThat(rateLimitCount(READ_BOOKING_POLICY))
                .isEqualTo(initialBookingCount + 1);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk());

        assertThat(rateLimitCount(READ_IP_POLICY))
                .isEqualTo(initialIpCount + 2);

        assertThat(rateLimitCount(READ_BOOKING_POLICY))
                .isEqualTo(initialBookingCount + 2);

        assertBookingUnchanged();
    }

    @Test
    void shouldNotConsumeRescheduleQuotaWhenReadingAvailability()
            throws Exception {

        long initialIpCount =
                rateLimitCount(RESCHEDULE_IP_POLICY);

        long initialBookingCount =
                rateLimitCount(RESCHEDULE_BOOKING_POLICY);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk());

        assertThat(rateLimitCount(RESCHEDULE_IP_POLICY))
                .isEqualTo(initialIpCount);

        assertThat(rateLimitCount(RESCHEDULE_BOOKING_POLICY))
                .isEqualTo(initialBookingCount);

        assertBookingUnchanged();
    }

    @Test
    void shouldNotConsumeBookingQuotaForInvalidCredential()
            throws Exception {

        long initialIpCount =
                rateLimitCount(READ_IP_POLICY);

        long initialBookingCount =
                rateLimitCount(READ_BOOKING_POLICY);

        availability(
                crypto.generateToken(),
                bookingDate,
                bookingDate
        )
                .andExpect(status().isUnauthorized());

        assertThat(rateLimitCount(READ_IP_POLICY))
                .isEqualTo(initialIpCount + 1);

        assertThat(rateLimitCount(READ_BOOKING_POLICY))
                .isEqualTo(initialBookingCount);

        assertBookingUnchanged();
    }

    @Test
    void shouldUseOriginalDurationAfterCatalogChanges()
            throws Exception {

        int updated = jdbc.update("""
                        UPDATE spa_services
                           SET duration_minutes = 90,
                               price = 250.00
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertThat(updated).isEqualTo(1);

        MvcResult result = availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMinutes")
                        .value(60))
                .andReturn();

        var response = mapper.readTree(
                result.getResponse().getContentAsString()
        );

        var slots = response
                .get("days")
                .get(0)
                .get("slots");

        assertThat(slots.size()).isPositive();

        for (var slot : slots) {

            Instant start = Instant.parse(
                    slot.get("start").stringValue()
            );

            Instant end = Instant.parse(
                    slot.get("end").stringValue()
            );

            assertThat(end)
                    .isEqualTo(start.plusSeconds(3600));
        }

        assertBookingUnchanged();
    }

    @Test
    void shouldRespectOriginalBufferBefore()
            throws Exception {

        setBookingBufferSnapshots(30, 0);

        Instant eightAm = bookingDate
                .atTime(8, 0)
                .atZone(ZONE)
                .toInstant();

        Instant eightFifteen = eightAm.plusSeconds(900);

        Instant eightThirty = eightAm.plusSeconds(1800);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMinutes")
                        .value(60))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(eightAm.toString()))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(eightFifteen.toString()))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(eightThirty.toString())));

        assertBookingUnchanged();
    }

    @Test
    void shouldRespectOriginalBufferAfter()
            throws Exception {

        setBookingBufferSnapshots(0, 30);

        Instant lastAllowed = bookingDate
                .atTime(18, 30)
                .atZone(ZONE)
                .toInstant();

        Instant invalidStart = bookingDate
                .atTime(18, 45)
                .atZone(ZONE)
                .toInstant();

        Instant nineteen = bookingDate
                .atTime(19, 0)
                .atZone(ZONE)
                .toInstant();

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMinutes")
                        .value(60))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(lastAllowed.toString())))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(invalidStart.toString()))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(nineteen.toString()))));

        assertBookingUnchanged();
    }

    @Test
    void shouldExcludeSlotsOccupiedByAnotherBooking()
            throws Exception {

        Instant occupiedStart =
                originalStart.plusSeconds(7200);

        Instant occupiedEnd =
                occupiedStart.plusSeconds(3600);

        PublicBookingFixture anotherBooking =
                createPublicBooking(
                        fixtureAt(occupiedStart)
                );

        assertThat(anotherBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                anotherBooking.tenantId(),
                anotherBooking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                occupiedStart.toString()
                        ))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                occupiedStart
                                        .minusSeconds(900)
                                        .toString()
                        ))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                occupiedEnd.toString()
                        )));

        assertBookingUnchanged();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldExcludeSlotsBlockedBySpaOrProfessional(
            boolean professionalBlock
    ) throws Exception {

        Instant blockedStart =
                originalStart.plusSeconds(7200);

        Instant blockedEnd =
                blockedStart.plusSeconds(3600);

        availabilityService.addBlock(
                fixture.tenantId(),
                professionalBlock
                        ? fixture.professionalId()
                        : null,
                blockedStart,
                blockedEnd,
                "Bloqueio de teste"
        );

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                blockedStart.toString()
                        ))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                blockedStart
                                        .minusSeconds(900)
                                        .toString()
                        ))))
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                blockedEnd.toString()
                        )));

        assertBookingUnchanged();
    }

    @Test
    void shouldReturnOnlySlotsWithinWorkingHours()
            throws Exception {

        Instant opening = bookingDate
                .atTime(8, 0)
                .atZone(ZONE)
                .toInstant();

        Instant closing = bookingDate
                .atTime(20, 0)
                .atZone(ZONE)
                .toInstant();

        MvcResult result = availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())
                .andReturn();

        var response = mapper.readTree(
                result.getResponse().getContentAsString()
        );

        var slots = response
                .get("days")
                .get(0)
                .get("slots");

        assertThat(slots.size()).isPositive();

        for (var slot : slots) {

            Instant start = Instant.parse(
                    slot.get("start").stringValue()
            );

            Instant end = Instant.parse(
                    slot.get("end").stringValue()
            );

            assertThat(start)
                    .isAfterOrEqualTo(opening);

            assertThat(end)
                    .isBeforeOrEqualTo(closing);

            assertThat(end)
                    .isEqualTo(start.plusSeconds(3600));
        }

        assertBookingUnchanged();
    }

    @Test
    void shouldRejectAvailabilityWhenPublicBookingIsDisabled()
            throws Exception {

        int updated = jdbc.update("""
                        UPDATE tenant_settings
                           SET public_booking_enabled = FALSE
                         WHERE tenant_id = ?
                        """,
                booking.tenantId()
        );

        assertThat(updated).isEqualTo(1);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isNotFound())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        assertBookingUnchanged();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "BOOKING_ACCESS_READ_IP",
            "BOOKING_ACCESS_READ_BOOKING"
    })
    void shouldFailClosedWhenAvailabilityRateLimitIsUnavailable(
            String policy
    ) throws Exception {

        jdbc.execute("""
                ALTER TABLE rate_limit_counters
                ADD CONSTRAINT ck_test_availability_rate_failure
                CHECK (policy <> '%s') NOT VALID
                """.formatted(policy));

        try {

            availability(
                    token,
                    bookingDate,
                    bookingDate
            )
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(
                            HttpHeaders.RETRY_AFTER,
                            "30"
                    ))
                    .andExpect(header().string(
                            HttpHeaders.CACHE_CONTROL,
                            "no-store"
                    ));

            assertBookingUnchanged();

        } finally {

            jdbc.execute("""
                    ALTER TABLE rate_limit_counters
                    DROP CONSTRAINT IF EXISTS
                        ck_test_availability_rate_failure
                    """);
        }

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk());

        assertBookingUnchanged();
    }

    @Test
    void shouldReleaseLogicalOccupancyOfUnprocessedExpiredBooking()
            throws Exception {

        Instant occupiedStart =
                originalStart.plusSeconds(7200);

        Instant occupiedEnd =
                occupiedStart.plusSeconds(3600);

        PublicBookingFixture expiredBooking =
                createPublicBooking(
                        fixtureAt(occupiedStart)
                );

        // Utilizar o relógio do PostgreSQL, pois a consulta
        // de ocupação utiliza statement_timestamp().
        Instant expiresAt = jdbc.queryForObject("""
                        SELECT clock_timestamp()
                               - INTERVAL '1 minute'
                        """,
                Timestamp.class
        ).toInstant();

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'PENDING_CONFIRMATION',
                               expires_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(expiresAt),
                expiredBooking.tenantId(),
                expiredBooking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())

                // O horário anteriormente ocupado deve
                // voltar a aparecer na disponibilidade.
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                occupiedStart.toString()
                        )))

                // Um horário que sobrepunha parcialmente
                // a reserva expirada também fica disponível.
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                occupiedStart
                                        .minusSeconds(900)
                                        .toString()
                        )))

                // O horário imediatamente posterior
                // permanece disponível.
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                occupiedEnd.toString()
                        )));

        String persistedStatus = jdbc.queryForObject("""
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                expiredBooking.tenantId(),
                expiredBooking.bookingId()
        );

        Instant persistedExpiration = jdbc.queryForObject("""
                        SELECT expires_at
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.class,
                expiredBooking.tenantId(),
                expiredBooking.bookingId()
        ).toInstant();

        // A consulta de disponibilidade não deve
        // modificar o status persistido da reserva.
        assertThat(persistedStatus)
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(persistedExpiration)
                .isEqualTo(expiresAt);

        // A consulta também não deve modificar
        // o agendamento que está sendo reagendado.
        assertBookingUnchanged();
    }

    @Test
    void shouldPreserveOccupancyOfPendingBookingBeforeExpiration()
            throws Exception {

        Instant occupiedStart =
                originalStart.plusSeconds(7200);

        Instant occupiedEnd =
                occupiedStart.plusSeconds(3600);

        PublicBookingFixture pendingBooking =
                createPublicBooking(
                        fixtureAt(occupiedStart)
                );

        Instant expiresAt = jdbc.queryForObject("""
                        SELECT clock_timestamp()
                               + INTERVAL '10 minutes'
                        """,
                Timestamp.class
        ).toInstant();

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'PENDING_CONFIRMATION',
                               expires_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(expiresAt),
                pendingBooking.tenantId(),
                pendingBooking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        availability(
                token,
                bookingDate,
                bookingDate
        )
                .andExpect(status().isOk())

                // Reserva pendente válida ocupa a agenda.
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                occupiedStart.toString()
                        ))))

                // Sobreposição parcial também é proibida.
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(not(hasItem(
                                occupiedStart
                                        .minusSeconds(900)
                                        .toString()
                        ))))

                // Intervalos adjacentes são permitidos.
                .andExpect(jsonPath("$.days[0].slots[*].start")
                        .value(hasItem(
                                occupiedEnd.toString()
                        )));

        String persistedStatus = jdbc.queryForObject("""
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                pendingBooking.tenantId(),
                pendingBooking.bookingId()
        );

        assertThat(persistedStatus)
                .isEqualTo("PENDING_CONFIRMATION");

        assertBookingUnchanged();
    }

    private Fixture fixtureAt(Instant start) {

        return new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                start
        );
    }

    private void setBookingBufferSnapshots(
            int beforeMinutes,
            int afterMinutes
    ) {

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET buffer_before_minutes_snapshot = ?,
                               buffer_after_minutes_snapshot = ?,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                beforeMinutes,
                afterMinutes,
                Timestamp.from(
                        originalStart.minus(
                                beforeMinutes,
                                ChronoUnit.MINUTES
                        )
                ),
                Timestamp.from(
                        originalStart.plus(
                                60L + afterMinutes,
                                ChronoUnit.MINUTES
                        )
                ),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private ResultActions availability(
            String rawToken,
            LocalDate from,
            LocalDate to
    ) throws Exception {

        MockHttpServletRequestBuilder request =
                get(path(booking))
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .with(servletRequest -> {

                            servletRequest.setRemoteAddr(
                                    CLIENT_IP
                            );

                            return servletRequest;
                        });

        if (rawToken != null) {

            request.header(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " + rawToken
            );
        }

        return mvc.perform(request);
    }

    private String path(
            PublicBookingFixture target
    ) {

        return "/api/v1/public/"
                + target.slug()
                + "/bookings/"
                + target.bookingId()
                + "/availability";
    }

    private String issueValidToken(
            PublicBookingFixture target
    ) {

        Instant now = mutableClock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        return issueToken(
                target,
                now.minusSeconds(1),
                now.plusSeconds(1800),
                null
        );
    }

    private String issueToken(
            PublicBookingFixture target,
            Instant createdAt,
            Instant expiresAt,
            Instant revokedAt
    ) {

        String rawToken = crypto.generateToken();

        transactions.executeWithoutResult(status ->
                tokens.save(
                        new PublicBookingAccessToken(
                                UUID.randomUUID(),
                                target.tenantId(),
                                target.bookingId(),
                                crypto.hashToken(rawToken),
                                createdAt,
                                expiresAt,
                                revokedAt
                        )
                )
        );

        return rawToken;
    }

    private void setStatus(String status) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                status,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private void setPendingExpiration(
            Instant expiresAt
    ) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'PENDING_CONFIRMATION',
                               expires_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(expiresAt),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private void updatePolicy(BookingPolicy policy) {

        transactions.executeWithoutResult(status ->
                assertThat(
                        bookingPolicies.update(
                                booking.tenantId(),
                                policy
                        )
                ).isTrue()
        );
    }

    private String currentStatus() {

        return jdbc.queryForObject(
                """
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private void assertBookingUnchanged() {

        Instant currentStart = jdbc.queryForObject(
                """
                        SELECT start_at
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.class,
                booking.tenantId(),
                booking.bookingId()
        ).toInstant();

        Long revision = jdbc.queryForObject(
                """
                        SELECT schedule_revision
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );

        Long historyCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );

        Long idempotencyCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM public_booking_reschedule_idempotency
                         WHERE tenant_id = ?
                           AND booking_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(currentStart)
                .isEqualTo(originalStart);

        assertThat(revision).isZero();

        assertThat(historyCount).isZero();

        assertThat(idempotencyCount).isZero();
    }

    private String managementPath() {

        return "/api/v1/public/"
                + booking.slug()
                + "/bookings/"
                + booking.bookingId();
    }

    private ResultActions consultBooking(
            String rawToken
    ) throws Exception {

        return mvc.perform(
                get(managementPath())
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + rawToken
                        )
                        .with(request -> {

                            request.setRemoteAddr(CLIENT_IP);

                            return request;
                        })
        );
    }

    private ResultActions reschedule(
            Instant expectedStart,
            long expectedRevision,
            Instant requestedStart
    ) throws Exception {

        return mvc.perform(
                post(managementPath() + "/reschedule")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
                        .header(
                                "Idempotency-Key",
                                UUID.randomUUID().toString()
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                mapper.writeValueAsString(
                                        Map.of(
                                                "expectedStart",
                                                expectedStart.toString(),
                                                "expectedScheduleRevision",
                                                expectedRevision,
                                                "start",
                                                requestedStart.toString(),
                                                "reason",
                                                "Teste de disponibilidade"
                                        )
                                )
                        )
                        .with(request -> {

                            request.setRemoteAddr(CLIENT_IP);

                            return request;
                        })
        );
    }

    private long rateLimitCount(String policy) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COALESCE(SUM(request_count), 0)
                        FROM rate_limit_counters
                        WHERE policy = ?
                        """,
                Long.class,
                policy
        );

        return count == null ? 0L : count;
    }
}
