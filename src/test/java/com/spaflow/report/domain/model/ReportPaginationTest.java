package com.spaflow.report.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportPaginationTest {

    @Test
    void shouldCalculateOffset() {

        var pagination = new ReportPagination(3, 50);

        assertThat(pagination.offset()).isEqualTo(150);
    }

    @Test
    void shouldAcceptFirstPage() {

        var pagination = new ReportPagination(0, 50);

        assertThat(pagination.offset()).isZero();
    }

    @Test
    void shouldRejectNegativePage() {

        assertThatThrownBy(
                () -> new ReportPagination(-1, 50)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectZeroSize() {

        assertThatThrownBy(
                () -> new ReportPagination(0, 0)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectSizeAboveMaximum() {

        assertThatThrownBy(
                () -> new ReportPagination(0, 201)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectExcessiveOffset() {

        assertThatThrownBy(
                () -> new ReportPagination(1000, 200)
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
