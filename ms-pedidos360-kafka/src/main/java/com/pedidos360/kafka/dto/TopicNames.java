package com.pedidos360.kafka.dto;

/** Reglas de nombres de topics compartidas por request y path variables. */
public final class TopicNames {

    public static final String PATTERN = "^[a-zA-Z0-9._-]{1,249}$";
    public static final String MESSAGE = "solo letras, números, punto, guion y guion bajo (máx. 249)";

    private TopicNames() {
    }
}
