package com.spaflow.shared.domain.policy;

/**
 * Política compartilhada para duração dos serviços,
 * buffers operacionais e geração de horários disponíveis.
 * <p>
 * Todos os valores são expressos em minutos.
 * <p>
 * Esta classe não possui dependências de frameworks
 * nem de módulos específicos do domínio.
 */
public final class ServiceDurationPolicy {

    public static final int MIN_DURATION_MINUTES = 5;

    public static final int MAX_DURATION_MINUTES = 480;

    public static final int MIN_BUFFER_MINUTES = 0;

    public static final int MAX_BUFFER_MINUTES = 240;

    public static final int MIN_SLOT_STEP_MINUTES = 5;

    public static final int MAX_SLOT_STEP_MINUTES = 120;

    public static final int DEFAULT_SLOT_STEP_MINUTES = 15;

    public static final int MIN_OCCUPIED_MINUTES =
            MIN_DURATION_MINUTES
                    + MIN_BUFFER_MINUTES
                    + MIN_BUFFER_MINUTES;

    public static final int MAX_OCCUPIED_MINUTES =
            MAX_DURATION_MINUTES
                    + MAX_BUFFER_MINUTES
                    + MAX_BUFFER_MINUTES;

    private ServiceDurationPolicy() {
    }

    /**
     * Verifica se a duração de um serviço está
     * dentro dos limites permitidos.
     */
    public static boolean isValidDuration(
            int durationMinutes
    ) {
        return durationMinutes >= MIN_DURATION_MINUTES
                && durationMinutes <= MAX_DURATION_MINUTES;
    }

    /**
     * Uma duração personalizada nula representa
     * a utilização da duração padrão do serviço.
     */
    public static boolean isValidCustomDuration(
            Integer customDurationMinutes
    ) {
        return customDurationMinutes == null
                || isValidDuration(customDurationMinutes);
    }

    /**
     * Verifica se um buffer operacional está
     * dentro dos limites permitidos.
     */
    public static boolean isValidBuffer(
            int bufferMinutes
    ) {
        return bufferMinutes >= MIN_BUFFER_MINUTES
                && bufferMinutes <= MAX_BUFFER_MINUTES;
    }

    /**
     * Verifica o intervalo utilizado na geração
     * dos horários disponíveis.
     */
    public static boolean isValidSlotStep(
            int stepMinutes
    ) {
        return stepMinutes >= MIN_SLOT_STEP_MINUTES
                && stepMinutes <= MAX_SLOT_STEP_MINUTES;
    }

    /**
     * Verifica todos os componentes que formam
     * o intervalo físico ocupado pelo atendimento.
     */
    public static boolean isValidScheduleDuration(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {
        return isValidDuration(durationMinutes)
                && isValidBuffer(bufferBeforeMinutes)
                && isValidBuffer(bufferAfterMinutes);
    }

    /**
     * Calcula o intervalo físico total ocupado,
     * considerando preparação, atendimento e pós-serviço.
     *
     * @throws IllegalArgumentException quando algum
     *                                  componente estiver fora dos limites permitidos.
     */
    public static int totalOccupiedMinutes(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        if (!isValidDuration(durationMinutes)) {
            throw new IllegalArgumentException(
                    durationValidationMessage()
            );
        }

        if (!isValidBuffer(bufferBeforeMinutes)) {
            throw new IllegalArgumentException(
                    bufferValidationMessage("Buffer anterior")
            );
        }

        if (!isValidBuffer(bufferAfterMinutes)) {
            throw new IllegalArgumentException(
                    bufferValidationMessage("Buffer posterior")
            );
        }

        return Math.addExact(
                durationMinutes,
                Math.addExact(
                        bufferBeforeMinutes,
                        bufferAfterMinutes
                )
        );
    }

    public static String durationValidationMessage() {
        return "A duração deve estar entre "
                + MIN_DURATION_MINUTES
                + " e "
                + MAX_DURATION_MINUTES
                + " minutos.";
    }

    public static String bufferValidationMessage(
            String field
    ) {
        return field
                + " deve estar entre "
                + MIN_BUFFER_MINUTES
                + " e "
                + MAX_BUFFER_MINUTES
                + " minutos.";
    }

    public static String slotStepValidationMessage() {
        return "O intervalo entre slots deve estar entre "
                + MIN_SLOT_STEP_MINUTES
                + " e "
                + MAX_SLOT_STEP_MINUTES
                + " minutos.";
    }
}
