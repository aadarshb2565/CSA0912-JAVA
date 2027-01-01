package com.flowcity.stm;

/**
 * An immutable versioned value: a value paired with a monotonic version counter.
 *
 * <p>Each successful write to a {@link Ref} bumps the version, enabling optimistic
 * concurrency control: a transaction validates that the versions it observed at
 * read time still match at commit time.
 *
 * @param <T> the value type
 */
public record Versioned<T>(T value, long version) {
}
