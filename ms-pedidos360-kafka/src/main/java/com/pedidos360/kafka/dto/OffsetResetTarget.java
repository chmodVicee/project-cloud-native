package com.pedidos360.kafka.dto;

/** Posición a la que se mueven los offsets de un consumer group. */
public enum OffsetResetTarget {
    /** Primer mensaje que conserva la partición: el grupo vuelve a procesar todo. */
    EARLIEST,
    /** Final de la partición: el grupo descarta lo pendiente y el lag queda en 0. */
    LATEST
}
