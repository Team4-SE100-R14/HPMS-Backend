package com.hpms.service.paraclinical;

/**
 * The answer of an operation that is safe to retry. {@code replayed} is true when the same caller had already made
 * exactly this change, so nothing was done this time and {@code body} is what the first call produced (or the current
 * state of the same thing). A replay writes no audit entry, uses no number and publishes no event.
 *
 * <p>The rule, the same for every operation of the paraclinical flow: a change already made by the same caller, with the
 * same content, is answered again with success; a change that the state or another caller's work stands in the way of
 * is still refused with 409.
 */
public record Idempotent<T>(T body, boolean replayed) {

    public static <T> Idempotent<T> fresh(T body) {
        return new Idempotent<>(body, false);
    }

    public static <T> Idempotent<T> replay(T body) {
        return new Idempotent<>(body, true);
    }
}
