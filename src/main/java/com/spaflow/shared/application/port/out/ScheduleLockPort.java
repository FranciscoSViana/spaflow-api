package com.spaflow.shared.application.port.out;

import java.util.UUID;

public interface ScheduleLockPort {

    /**
     * Adquire um bloqueio exclusivo da agenda do tenant.
     * <p>
     * O bloqueio deve permanecer ativo durante toda
     * a transação corrente.
     * <p>
     * A implementação deve rejeitar chamadas realizadas
     * fora de uma transação de escrita.
     *
     * @param tenantId identificador do estabelecimento
     */
    void acquire(UUID tenantId);
}
