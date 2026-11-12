package com.hpms.entity.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Counter behind identifiers such as {@code NV-26-0001}: one row per prefix and year.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "code_sequence")
public class CodeSequence {

    /** Prefix and two-digit year, e.g. {@code NV-26}. */
    @Id
    @Column(name = "sequence_key", length = 20)
    private String sequenceKey;

    @Column(name = "last_value", nullable = false)
    private int lastValue;
}
