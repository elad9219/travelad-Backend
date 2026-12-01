package com.example.travelad.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

@Configuration(proxyBeanMethods = false)
public class PublicRequestLimits implements WebMvcConfigurer {

    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD");
    private static final Set<String> HISTORY_WRITE_METHODS =
            Set.of("POST", "DELETE");

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // The hotel list can also call Google Places to resolve a city.
        registry.addInterceptor(new RequestGate(
                        20, 1, 8, READ_METHODS, System::nanoTime))
                .addPathPatterns("/api/places/search", "/hotels/by-city-name");

        registry.addInterceptor(new RequestGate(
                        12, 2, 4, READ_METHODS, System::nanoTime))
                .addPathPatterns("/api/places/photo");

        registry.addInterceptor(new RequestGate(
                        16, 1, 6, READ_METHODS, System::nanoTime))
                .addPathPatterns("/weather");

        registry.addInterceptor(new RequestGate(
                        8, 2, 3, READ_METHODS, System::nanoTime))
                .addPathPatterns("/api/geoapify/places");

        registry.addInterceptor(new RequestGate(
                        20, 1, 6, READ_METHODS, System::nanoTime))
                .addPathPatterns("/flights", "/flights/advancedFlightSearch");

        registry.addInterceptor(new RequestGate(
                        24, 1, 6, READ_METHODS, System::nanoTime))
                .addPathPatterns("/iata-codes");

        // History reads have an independent request budget.
        registry.addInterceptor(new RequestGate(
                        32, 1, 8, READ_METHODS, System::nanoTime))
                .addPathPatterns(
                        "/cache/cities",
                        "/api/places/cache/cities"
                );

        // All history mutations share a separate request budget.
        registry.addInterceptor(new RequestGate(
                        16, 1, 4, HISTORY_WRITE_METHODS, System::nanoTime))
                .addPathPatterns(
                        "/cache/cities",
                        "/cache/cities/clear",
                        "/api/places/cache/cities",
                        "/api/places/cache/cities/clear"
                );
    }

    static final class RequestGate implements HandlerInterceptor {

        private final int capacity;
        private final long refillInterval;
        private final int maxInFlight;
        private final Set<String> methods;
        private final LongSupplier clock;

        private int tokens;
        private int inFlight;
        private long lastRefill;

        RequestGate(int capacity,
                    int refillSeconds,
                    int maxInFlight,
                    Set<String> methods,
                    LongSupplier clock) {
            this.capacity = capacity;
            this.refillInterval = TimeUnit.SECONDS.toNanos(refillSeconds);
            this.maxInFlight = maxInFlight;
            this.methods = Set.copyOf(methods);
            this.clock = clock;
            this.tokens = capacity;
            this.lastRefill = clock.getAsLong();
        }

        @Override
        public boolean preHandle(HttpServletRequest request,
                                 HttpServletResponse response,
                                 Object handler) {
            if (!limited(request)) {
                return true;
            }

            long retryAfter = acquire();

            if (retryAfter == 0) {
                return true;
            }

            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader(
                    HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");

            return false;
        }

        @Override
        public void afterCompletion(HttpServletRequest request,
                                    HttpServletResponse response,
                                    Object handler,
                                    Exception exception) {
            // Spring calls this only after a successful preHandle.
            if (limited(request)) {
                release();
            }
        }

        private boolean limited(HttpServletRequest request) {
            return methods.contains(request.getMethod());
        }

        private synchronized long acquire() {
            long now = clock.getAsLong();
            long elapsed = now - lastRefill;
            long refilled = elapsed / refillInterval;

            if (refilled > 0) {
                tokens += (int) Math.min(capacity - tokens, refilled);
                lastRefill = tokens == capacity
                        ? now
                        : lastRefill + refilled * refillInterval;
            }

            if (tokens == 0) {
                long remaining = refillInterval - (now - lastRefill);
                return TimeUnit.NANOSECONDS.toSeconds(remaining - 1) + 1;
            }

            if (inFlight >= maxInFlight) {
                return 1;
            }

            tokens--;
            inFlight++;

            return 0;
        }

        private synchronized void release() {
            inFlight--;
        }
    }
}
