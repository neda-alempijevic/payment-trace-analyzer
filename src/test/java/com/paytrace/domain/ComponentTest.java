package com.paytrace.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ComponentTest {

    @ParameterizedTest
    @MethodSource("requestRoute")
    void nextFollowsRequestRoute(Component component, Optional<Component> expected) {
        assertEquals(expected, component.next());
    }

    static Stream<Arguments> requestRoute() {
        return Stream.of(
                Arguments.of(Component.ATM_GATEWAY, Optional.of(Component.SWITCH)),
                Arguments.of(Component.SWITCH, Optional.of(Component.PAYMENT_HOST)),
                Arguments.of(Component.PAYMENT_HOST, Optional.of(Component.ISSUER_BANK)),
                Arguments.of(Component.ISSUER_BANK, Optional.empty())
        );
    }
}
