package com.spaflow.shared.domain.policy;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class ScheduleTimePolicy {

    private ScheduleTimePolicy() {
    }

    /**
     * Classificação de um horário local considerando
     * as regras temporais do timezone.
     */
    public enum LocalTimeStatus {

        VALID,

        NONEXISTENT,

        AMBIGUOUS
    }

    /**
     * Intervalo absoluto com semântica [start, end).
     * <p>
     * Intervalos vazios são permitidos para representar
     * datas locais inexistentes.
     */
    public record InstantInterval(
            Instant start,
            Instant end
    ) {

        public InstantInterval {

            Objects.requireNonNull(
                    start,
                    "Início do intervalo obrigatório."
            );

            Objects.requireNonNull(
                    end,
                    "Final do intervalo obrigatório."
            );

            if (end.isBefore(start)) {

                throw new IllegalArgumentException(
                        "O final não pode ser anterior ao início."
                );
            }
        }

        public boolean isEmpty() {

            return start.equals(end);
        }

        public Duration duration() {

            return Duration.between(start, end);
        }

        public boolean contains(Instant instant) {

            Objects.requireNonNull(
                    instant,
                    "Instante obrigatório."
            );

            return !instant.isBefore(start)
                    && instant.isBefore(end);
        }

        public boolean covers(InstantInterval other) {

            Objects.requireNonNull(
                    other,
                    "Intervalo obrigatório."
            );

            return !other.start().isBefore(start)
                    && !other.end().isAfter(end);
        }

        public boolean overlaps(InstantInterval other) {

            Objects.requireNonNull(
                    other,
                    "Intervalo obrigatório."
            );

            if (isEmpty() || other.isEmpty()) {
                return false;
            }

            return start.isBefore(other.end())
                    && other.start().isBefore(end);
        }

        public Optional<InstantInterval> intersection(
                InstantInterval other
        ) {

            Objects.requireNonNull(
                    other,
                    "Intervalo obrigatório."
            );

            if (!overlaps(other)) {
                return Optional.empty();
            }

            Instant intersectionStart =
                    start.isAfter(other.start())
                            ? start
                            : other.start();

            Instant intersectionEnd =
                    end.isBefore(other.end())
                            ? end
                            : other.end();

            return Optional.of(
                    new InstantInterval(
                            intersectionStart,
                            intersectionEnd
                    )
            );
        }
    }

    /**
     * Intervalo do atendimento e intervalo físico
     * ocupado pelo profissional.
     */
    public record BookingIntervals(
            InstantInterval service,
            InstantInterval occupied
    ) {

        public BookingIntervals {

            Objects.requireNonNull(
                    service,
                    "Intervalo do serviço obrigatório."
            );

            Objects.requireNonNull(
                    occupied,
                    "Intervalo ocupado obrigatório."
            );

            if (service.isEmpty() || occupied.isEmpty()) {

                throw new IllegalArgumentException(
                        "Os intervalos do agendamento "
                                + "não podem ser vazios."
                );
            }

            if (!occupied.covers(service)) {

                throw new IllegalArgumentException(
                        "O intervalo ocupado deve conter "
                                + "todo o atendimento."
                );
            }
        }
    }

    /**
     * Classifica um horário local sem realizar
     * ajustes automáticos durante transições DST.
     */
    public static LocalTimeStatus classifyLocalTime(
            LocalDateTime localDateTime,
            ZoneId zone
    ) {

        Objects.requireNonNull(
                localDateTime,
                "Data e horário local obrigatórios."
        );

        Objects.requireNonNull(
                zone,
                "Timezone obrigatório."
        );

        List<ZoneOffset> offsets =
                zone.getRules()
                        .getValidOffsets(localDateTime);

        if (offsets.isEmpty()) {

            return LocalTimeStatus.NONEXISTENT;
        }

        if (offsets.size() != 1) {

            return LocalTimeStatus.AMBIGUOUS;
        }

        return LocalTimeStatus.VALID;
    }

    /**
     * Converte somente horários locais que possuem
     * exatamente um offset válido.
     * <p>
     * Horários inexistentes ou ambíguos não são
     * ajustados automaticamente.
     */
    public static Optional<Instant> resolveUniqueInstant(
            LocalDateTime localDateTime,
            ZoneId zone
    ) {

        Objects.requireNonNull(
                localDateTime,
                "Data e horário local obrigatórios."
        );

        Objects.requireNonNull(
                zone,
                "Timezone obrigatório."
        );

        List<ZoneOffset> offsets =
                zone.getRules()
                        .getValidOffsets(localDateTime);

        if (offsets.size() != 1) {

            return Optional.empty();
        }

        return Optional.of(
                localDateTime.toInstant(
                        offsets.getFirst()
                )
        );
    }

    public static Optional<Instant> resolveUniqueInstant(
            LocalDate date,
            LocalTime time,
            ZoneId zone
    ) {

        Objects.requireNonNull(
                date,
                "Data obrigatória."
        );

        Objects.requireNonNull(
                time,
                "Horário obrigatório."
        );

        return resolveUniqueInstant(
                LocalDateTime.of(date, time),
                zone
        );
    }

    /**
     * Retorna a data comercial do tenant
     * correspondente a um instante absoluto.
     */
    public static LocalDate businessDate(
            Instant instant,
            ZoneId zone
    ) {

        Objects.requireNonNull(
                instant,
                "Instante obrigatório."
        );

        Objects.requireNonNull(
                zone,
                "Timezone obrigatório."
        );

        return instant.atZone(zone)
                .toLocalDate();
    }

    /**
     * Retorna os limites absolutos de uma data local.
     * <p>
     * Não assume que um dia possui 24 horas.
     */
    public static InstantInterval dayInterval(
            LocalDate date,
            ZoneId zone
    ) {

        Objects.requireNonNull(
                date,
                "Data obrigatória."
        );

        Objects.requireNonNull(
                zone,
                "Timezone obrigatório."
        );

        Instant start = date
                .atStartOfDay(zone)
                .toInstant();

        Instant end = date
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant();

        return new InstantInterval(
                start,
                end
        );
    }

    /**
     * Verifica se a data comercial realmente existe.
     * <p>
     * Algumas alterações históricas de timezone
     * eliminaram datas locais completas.
     */
    public static boolean isExistingDate(
            LocalDate date,
            ZoneId zone
    ) {

        return !dayInterval(date, zone)
                .isEmpty();
    }

    /**
     * Converte um expediente local em intervalo absoluto.
     * <p>
     * Política conservadora:
     * se algum dos limites for ambíguo ou inexistente,
     * o expediente não será disponibilizado.
     */
    public static Optional<InstantInterval> resolveWorkingWindow(
            LocalDate date,
            LocalTime start,
            LocalTime end,
            ZoneId zone
    ) {

        Objects.requireNonNull(
                date,
                "Data obrigatória."
        );

        Objects.requireNonNull(
                start,
                "Início do expediente obrigatório."
        );

        Objects.requireNonNull(
                end,
                "Final do expediente obrigatório."
        );

        Objects.requireNonNull(
                zone,
                "Timezone obrigatório."
        );

        if (!end.isAfter(start)) {

            throw new IllegalArgumentException(
                    "O final do expediente deve ser "
                            + "posterior ao início."
            );
        }

        Optional<Instant> resolvedStart =
                resolveUniqueInstant(
                        date,
                        start,
                        zone
                );

        Optional<Instant> resolvedEnd =
                resolveUniqueInstant(
                        date,
                        end,
                        zone
                );

        if (resolvedStart.isEmpty()
                || resolvedEnd.isEmpty()) {

            return Optional.empty();
        }

        Instant absoluteStart = resolvedStart.get();

        Instant absoluteEnd = resolvedEnd.get();

        if (!absoluteEnd.isAfter(absoluteStart)) {

            return Optional.empty();
        }

        return Optional.of(
                new InstantInterval(
                        absoluteStart,
                        absoluteEnd
                )
        );
    }

    /**
     * Calcula a duração real do atendimento e
     * os buffers sobre a linha temporal absoluta.
     */
    public static BookingIntervals bookingIntervals(
            Instant serviceStart,
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        Objects.requireNonNull(
                serviceStart,
                "Início do atendimento obrigatório."
        );

        // Reutiliza a política de duração já validada.
        ServiceDurationPolicy.totalOccupiedMinutes(
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes
        );

        Instant serviceEnd = serviceStart.plus(
                durationMinutes,
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = serviceStart.minus(
                bufferBeforeMinutes,
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = serviceEnd.plus(
                bufferAfterMinutes,
                ChronoUnit.MINUTES
        );

        return new BookingIntervals(
                new InstantInterval(
                        serviceStart,
                        serviceEnd
                ),
                new InstantInterval(
                        occupiedStart,
                        occupiedEnd
                )
        );
    }

    /**
     * Alinha um horário à grade comercial do tenant.
     * <p>
     * A grade é ancorada na meia-noite local,
     * independentemente do início do expediente.
     * <p>
     * Exemplos para step = 15:
     * 09:00:00 -> 09:00
     * 09:01:00 -> 09:15
     * 09:15:01 -> 09:30
     */
    public static LocalDateTime alignToSlotGrid(
            LocalDateTime candidate,
            int stepMinutes
    ) {

        Objects.requireNonNull(
                candidate,
                "Horário candidato obrigatório."
        );

        if (!ServiceDurationPolicy.isValidSlotStep(
                stepMinutes
        )) {

            throw new IllegalArgumentException(
                    ServiceDurationPolicy
                            .slotStepValidationMessage()
            );
        }

        LocalDateTime midnight = candidate
                .toLocalDate()
                .atStartOfDay();

        long elapsedMinutes = Duration.between(
                midnight,
                candidate
        ).toMinutes();

        long alignedMinutes =
                ((elapsedMinutes + stepMinutes - 1)
                        / stepMinutes)
                        * stepMinutes;

        LocalDateTime aligned =
                midnight.plusMinutes(alignedMinutes);

        if (aligned.isBefore(candidate)) {

            aligned = aligned.plusMinutes(stepMinutes);
        }

        // A grade do próximo dia começa novamente
        // na meia-noite local.
        LocalDateTime nextMidnight = midnight.plusDays(1);

        if (!aligned.isBefore(nextMidnight)) {

            return nextMidnight;
        }

        return aligned;
    }
}
