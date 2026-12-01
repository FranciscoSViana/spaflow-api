package com.spaflow.shared.application.port.out;

import java.time.Instant;

/**
 * Fornece a referência temporal do banco de dados.
 * <p>
 * Deve ser utilizado em operações cuja decisão temporal
 * precisa ser consistente com as validações realizadas
 * pelo banco de dados.
 */
public interface DatabaseTimePort {

    /**
     * Retorna o instante atual do servidor de banco de dados.
     * <p>
     * A referência não deve ficar congelada no início
     * da transação.
     *
     * @return instante atual do banco de dados
     */
    Instant now();
}
