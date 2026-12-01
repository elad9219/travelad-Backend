package com.example.travelad.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicRequestLimitsTest {

    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD");
    private static final Set<String> WRITE_METHODS = Set.of("POST", "DELETE");

    private final AtomicLong clock = new AtomicLong();
    private final Object handler = new Object();

    @Test
    void exhaustedBurstReturns429AndRefillsIncrementally() {
        var gate = new PublicRequestLimits.RequestGate(
                2, 2, 2, READ_METHODS, clock::get);

        var request = new MockHttpServletRequest(
                "GET", "/api/places/search");
        var response = new MockHttpServletResponse();

        for (int i = 0; i < 2; i++) {
            assertTrue(gate.preHandle(request, response, handler));
            gate.afterCompletion(request, response, handler, null);
        }

        assertFalse(gate.preHandle(request, response, handler));
        assertEquals(429, response.getStatus());
        assertEquals("2", response.getHeader("Retry-After"));
        assertEquals("no-store", response.getHeader("Cache-Control"));

        clock.set(TimeUnit.SECONDS.toNanos(1));

        assertFalse(gate.preHandle(request, response, handler));
        assertEquals("1", response.getHeader("Retry-After"));

        clock.set(TimeUnit.SECONDS.toNanos(2));

        assertTrue(gate.preHandle(request, response, handler));
        gate.afterCompletion(request, response, handler, null);

        assertFalse(gate.preHandle(request, response, handler));
    }

    @Test
    void capsConcurrentWorkAndReleasesTheSlotAfterAHandlerFailure() {
        var gate = new PublicRequestLimits.RequestGate(
                2, 1, 1, READ_METHODS, clock::get);

        var get = new MockHttpServletRequest(
                "GET", "/api/places/search");
        var head = new MockHttpServletRequest(
                "HEAD", "/hotels/by-city-name");

        var response = new MockHttpServletResponse();

        assertTrue(gate.preHandle(get, response, handler));
        assertFalse(gate.preHandle(head, response, handler));
        assertEquals("1", response.getHeader("Retry-After"));

        gate.afterCompletion(
                get, response, handler, new IllegalStateException());

        assertTrue(gate.preHandle(
                head, new MockHttpServletResponse(), handler));
    }

    @Test
    void historyReadsHaveAnIndependentBudget() {
        var gate = new PublicRequestLimits.RequestGate(
                1, 1, 1, READ_METHODS, clock::get);

        var get = new MockHttpServletRequest(
                "GET", "/cache/cities");
        var head = new MockHttpServletRequest(
                "HEAD", "/api/places/cache/cities");

        var response = new MockHttpServletResponse();

        assertTrue(gate.preHandle(get, response, handler));
        gate.afterCompletion(get, response, handler, null);

        assertFalse(gate.preHandle(head, response, handler));
        assertEquals(429, response.getStatus());

        for (String method : WRITE_METHODS) {
            var request = new MockHttpServletRequest(
                    method, "/cache/cities");

            assertTrue(gate.preHandle(request, response, handler));
            gate.afterCompletion(request, response, handler, null);
        }
    }

    @Test
    void historyMutationsShareTheWriteBudget() {
        var gate = new PublicRequestLimits.RequestGate(
                1, 1, 1, WRITE_METHODS, clock::get);

        var post = new MockHttpServletRequest(
                "POST", "/cache/cities");

        var response = new MockHttpServletResponse();

        assertTrue(gate.preHandle(post, response, handler));
        gate.afterCompletion(post, response, handler, null);

        for (String path : List.of(
                "/cache/cities",
                "/cache/cities/clear",
                "/api/places/cache/cities",
                "/api/places/cache/cities/clear")) {

            var delete = new MockHttpServletRequest("DELETE", path);

            assertFalse(gate.preHandle(delete, response, handler));
            assertEquals(429, response.getStatus());
        }
    }

    @Test
    void preflightRequestsDoNotConsumeEitherHistoryBudget() {
        for (Set<String> methods : List.of(READ_METHODS, WRITE_METHODS)) {
            var gate = new PublicRequestLimits.RequestGate(
                    1, 1, 1, methods, clock::get);

            var options = new MockHttpServletRequest(
                    "OPTIONS", "/cache/cities");

            var response = new MockHttpServletResponse();

            assertTrue(gate.preHandle(options, response, handler));
            gate.afterCompletion(options, response, handler, null);

            var request = new MockHttpServletRequest(
                    methods.iterator().next(), "/cache/cities");

            assertTrue(gate.preHandle(request, response, handler));
        }
    }

    @Test
    void historyRoutesAreCoveredByRegisteredInterceptors() {
        var registry = new TestInterceptorRegistry();

        new PublicRequestLimits().addInterceptors(registry);

        assertEquals(2, matchingInterceptors(
                registry, "/cache/cities"));

        assertEquals(2, matchingInterceptors(
                registry, "/api/places/cache/cities"));

        assertEquals(1, matchingInterceptors(
                registry, "/cache/cities/clear"));

        assertEquals(1, matchingInterceptors(
                registry, "/api/places/cache/cities/clear"));
    }

    @Test
    void flightAndAirportMetadataRoutesHaveARequestBudget() {
        var registry = new TestInterceptorRegistry();
        new PublicRequestLimits().addInterceptors(registry);

        assertEquals(1, matchingInterceptors(registry, "/flights"));
        assertEquals(1, matchingInterceptors(registry, "/flights/advancedFlightSearch"));
        assertEquals(1, matchingInterceptors(registry, "/iata-codes"));
    }

    private long matchingInterceptors(
            TestInterceptorRegistry registry, String path) {

        var request = new MockHttpServletRequest("GET", path);

        ServletRequestPathUtils.parseAndCache(request);

        return registry.registeredInterceptors().stream()
                .filter(MappedInterceptor.class::isInstance)
                .map(MappedInterceptor.class::cast)
                .filter(interceptor -> interceptor.matches(request))
                .count();
    }

    private static final class TestInterceptorRegistry
            extends InterceptorRegistry {

        List<Object> registeredInterceptors() {
            return getInterceptors();
        }
    }
}
