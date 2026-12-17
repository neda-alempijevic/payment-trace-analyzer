package com.paytrace.domain;

import java.time.Duration;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * One cardholder transaction and its log events in timeline order.
 * The event list is immutable.
 */
public record TransactionTrace(CorrelationKey key, List<LogEvent> events) {

    public TransactionTrace {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(events, "events");
        if (events.isEmpty()) {
            throw new IllegalArgumentException("events must not be empty");
        }
        for (LogEvent event : events) {
            Objects.requireNonNull(event, "events");
            if (!key.equals(event.key())) {
                throw new IllegalArgumentException("event key does not match the trace");
            }
        }
        events = List.copyOf(events);
    }

    public Optional<LogEvent> first(Component component, Direction direction, Mti mti) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(direction, "direction");
        return events.stream()
                .filter(event -> matches(event, component, direction, mti))
                .findFirst();
    }

    public List<LogEvent> all(Component component, Direction direction, Mti mti) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(direction, "direction");
        return events.stream()
                .filter(event -> matches(event, component, direction, mti))
                .toList();
    }

    public boolean has(Component component, Direction direction, Mti mti) {
        return first(component, direction, mti).isPresent();
    }

    public Optional<LogEvent> firstLocal(Component component, String eventName) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(eventName, "eventName");
        return events.stream()
                .filter(event -> event.component() == component
                        && event.direction() == Direction.LOCAL
                        && eventName.equals(event.eventType()))
                .findFirst();
    }

    /** Elapsed time from the first event in the timeline to the last. */
    public Duration totalDuration() {
        return Duration.between(events.get(0).timestamp(), events.get(events.size() - 1).timestamp());
    }

    public Set<Component> components() {
        Set<Component> seen = EnumSet.noneOf(Component.class);
        for (LogEvent event : events) {
            seen.add(event.component());
        }
        return Collections.unmodifiableSet(seen);
    }

    private static boolean matches(LogEvent event, Component component, Direction direction, Mti mti) {
        return event.component() == component
                && event.direction() == direction
                && event.mti() == mti;
    }
}
