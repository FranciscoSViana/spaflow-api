package com.spaflow.notification.application;

import com.spaflow.notification.application.model.NotificationPage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationPageTest {

    @Test
    void shouldCreateEmptyPage() {

        var result = NotificationPage.from(
                List.<String>of(),
                0,
                20
        );

        assertThat(result.content()).isEmpty();

        assertThat(result.hasNext()).isFalse();

        assertThat(result.page()).isZero();

        assertThat(result.size()).isEqualTo(20);
    }

    @Test
    void shouldDetectNextPage() {

        var result = NotificationPage.from(
                List.of("A", "B", "C"),
                0,
                2
        );

        assertThat(result.content())
                .containsExactly("A", "B");

        assertThat(result.hasNext()).isTrue();
    }

    @Test
    void shouldNotReportNextPageWhenLastPageIsFull() {

        var result = NotificationPage.from(
                List.of("A", "B"),
                1,
                2
        );

        assertThat(result.content())
                .containsExactly("A", "B");

        assertThat(result.hasNext()).isFalse();
    }

    @Test
    void shouldHandlePartiallyFilledPage() {

        var result = NotificationPage.from(
                List.of("A"),
                2,
                20
        );

        assertThat(result.content())
                .containsExactly("A");

        assertThat(result.hasNext()).isFalse();
    }

    @Test
    void shouldCalculateOffset() {

        assertThat(
                NotificationPage.offset(3, 20)
        ).isEqualTo(60);
    }

    @Test
    void shouldRequestOneAdditionalRecord() {

        assertThat(
                NotificationPage.limit(0, 100)
        ).isEqualTo(101);
    }

    @Test
    void shouldAcceptMaximumOffset() {

        assertThat(
                NotificationPage.offset(1000, 100)
        ).isEqualTo(100000);
    }

    @ParameterizedTest
    @CsvSource({
            "-1,20",
            "0,0",
            "0,-1",
            "0,101",
            "1001,100",
            "2147483647,100"
    })
    void shouldRejectInvalidPagination(
            int page,
            int size
    ) {

        assertThatThrownBy(
                () -> NotificationPage.offset(
                        page,
                        size
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    @Test
    void shouldPreserveMetadataWhenMapping() {

        var original = NotificationPage.from(
                List.of("A", "BB", "CCC"),
                3,
                2
        );

        var mapped = original.map(String::length);

        assertThat(mapped.content())
                .containsExactly(1, 2);

        assertThat(mapped.page()).isEqualTo(3);

        assertThat(mapped.size()).isEqualTo(2);

        assertThat(mapped.hasNext()).isTrue();
    }

    @Test
    void shouldProtectContentFromExternalMutation() {

        var source = new ArrayList<>(
                List.of("A", "B")
        );

        var result = NotificationPage.from(
                source,
                0,
                2
        );

        source.clear();

        assertThat(result.content())
                .containsExactly("A", "B");
    }

    @Test
    void shouldReturnImmutableContent() {

        var result = NotificationPage.from(
                List.of("A"),
                0,
                2
        );

        assertThatThrownBy(
                () -> result.content().add("B")
        ).isInstanceOf(
                UnsupportedOperationException.class
        );
    }

    @Test
    void shouldRejectUnexpectedQueryResultSize() {

        assertThatThrownBy(
                () -> NotificationPage.from(
                        List.of("A", "B", "C", "D"),
                        0,
                        2
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    @Test
    void shouldRejectNullRecords() {

        assertThatThrownBy(
                () -> NotificationPage.from(
                        null,
                        0,
                        20
                )
        ).isInstanceOf(
                NullPointerException.class
        );
    }

    @Test
    void shouldRejectInconsistentContinuation() {

        assertThatThrownBy(
                () -> new NotificationPage<>(
                        List.of("A"),
                        0,
                        20,
                        true
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );
    }
}
